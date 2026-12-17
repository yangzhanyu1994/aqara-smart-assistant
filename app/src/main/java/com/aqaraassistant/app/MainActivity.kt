package com.aqaraassistant.app

import android.Manifest
import android.os.Build
import android.os.SystemClock
import android.speech.SpeechRecognizer
import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.core.app.NotificationManagerCompat
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import coil.ImageLoader
import coil.compose.rememberAsyncImagePainter
import coil.decode.SvgDecoder
import com.aqaraassistant.app.automation.AutomationAction
import com.aqaraassistant.app.automation.AutomationActionKind
import com.aqaraassistant.app.automation.AutomationDeviceAction
import com.aqaraassistant.app.automation.AutomationTimeTrigger
import com.aqaraassistant.app.automation.AutomationTrigger
import com.aqaraassistant.app.automation.AiSceneAiCodegen
import com.aqaraassistant.app.automation.AiSceneDraft
import com.aqaraassistant.app.automation.AutomationAiCodegen
import com.aqaraassistant.app.automation.AutomationAiDraft
import com.aqaraassistant.app.automation.AutomationRuleStore
import com.aqaraassistant.app.automation.AutomationConditionKind
import com.aqaraassistant.app.automation.AutomationRuleCompat
import com.aqaraassistant.app.automation.AutomationTriggerKind
import com.aqaraassistant.app.automation.ManualAutomationForm
import com.aqaraassistant.app.home.AutomationEditorCallbacks
import com.aqaraassistant.app.home.AutomationSceneOption
import com.aqaraassistant.app.home.V3AutomationEditorHost
import com.aqaraassistant.app.automation.DeviceResolveHint
import com.aqaraassistant.app.automation.LocalAutomationRule
import com.aqaraassistant.app.automation.runtime.AutomationBootstrap
import com.aqaraassistant.app.automation.runtime.AutomationNotificationHelper
import com.aqaraassistant.app.automation.runtime.AutomationRuntimeBridge
import com.aqaraassistant.app.automation.runtime.AutomationRuntimeHandler
import com.aqaraassistant.app.assistant.V3AssistantMode
import com.aqaraassistant.app.assistant.V3AssistantScreen
import com.aqaraassistant.app.assistant.V3AssistantUiState
import com.aqaraassistant.app.assistant.V3ChatMessage
import com.aqaraassistant.app.assistant.V3ChatRole
import com.aqaraassistant.app.home.DevicePowerStateMerge
import com.aqaraassistant.app.home.V3HomeDevice
import com.aqaraassistant.app.home.V3HomeDeviceKind
import com.aqaraassistant.app.home.V3HomeRoom
import com.aqaraassistant.app.home.V3HomeScreen
import com.aqaraassistant.app.home.V3HomeSummary
import com.aqaraassistant.app.home.V3HomeUiState
import com.aqaraassistant.app.home.V3LightPowerPanel
import com.aqaraassistant.app.home.V3LightPowerUi
import com.aqaraassistant.app.home.V3SceneItem
import com.aqaraassistant.app.home.V3SceneScreen
import com.aqaraassistant.app.home.V3SceneUiState
import com.aqaraassistant.app.home.action
import com.aqaraassistant.app.home.opposite
import com.aqaraassistant.app.home.reading
import com.aqaraassistant.app.model.TextModelProfile
import com.aqaraassistant.app.model.TextModelProtocol
import com.aqaraassistant.app.calendar.CalendarLlmTools
import com.aqaraassistant.app.calendar.DeviceCalendarReader
import com.aqaraassistant.app.time.LlmCurrentTime
import com.aqaraassistant.app.aqaramcp.AqaraMcpChatRuntime
import com.aqaraassistant.app.aqaramcp.AqaraMcpToolNaming
import com.aqaraassistant.app.aqaramcp.LocalOperationLogTool
import com.aqaraassistant.app.aqaramcp.LlmDeviceControlPolicy
import com.aqaraassistant.app.aqaramcp.LlmToolAggregate
import com.aqaraassistant.app.aqaramcp.McpToolRiskLevel
import com.aqaraassistant.agent.AgentConfig
import com.aqaraassistant.agent.AgentExecutionStatus
import com.aqaraassistant.agent.AgentStepTrace
import com.aqaraassistant.agent.performanceDiagnosticLine
import com.aqaraassistant.agent.AgentToolExecutor
import com.aqaraassistant.agent.BulkLightBatch
import com.aqaraassistant.agent.BulkLightCommand
import com.aqaraassistant.agent.BulkLightDevice
import com.aqaraassistant.agent.BulkLightIntent
import com.aqaraassistant.agent.BulkLightWriteResult
import com.aqaraassistant.agent.BulkPower
import com.aqaraassistant.agent.RoomLightLevelIntent
import com.aqaraassistant.agent.ExplicitPowerGuard
import com.aqaraassistant.agent.PendingConfirmation
import com.aqaraassistant.agent.SmartHomeAgentOrchestrator
import com.aqaraassistant.agent.ToolExecutionOutcome
import com.aqaraassistant.agent.HomeStatusIntent
import com.aqaraassistant.agent.ToolSelector
import mcp.DeviceVerifyOutcome
import com.aqaraassistant.app.model.TextModelBuiltinProfiles
import com.aqaraassistant.app.model.ModelRouteDecision
import com.aqaraassistant.app.model.ModelRunModePolicy
import com.aqaraassistant.app.model.hydrateTextModelProfiles
import com.aqaraassistant.app.model.openTextModelGateway
import com.aqaraassistant.app.model.textModelSupportsTools
import com.aqaraassistant.app.storage.ModelRunMode
import com.aqaraassistant.localllm.LocalModelInstallState
import com.aqaraassistant.localllm.LocalModelManager
import com.aqaraassistant.app.location.HomeLocationChip
import com.aqaraassistant.app.location.HomeLocationResolver
import com.aqaraassistant.app.permissions.AppPermissionKind
import com.aqaraassistant.app.permissions.AppPermissionStatus
import com.aqaraassistant.app.permissions.PermissionRequestHelper
import com.aqaraassistant.app.readiness.AppReadinessInput
import com.aqaraassistant.app.readiness.AppSessionReadiness
import com.aqaraassistant.app.home.AppUpdateFlowOverlay
import com.aqaraassistant.app.update.ApkDownloadProgress
import com.aqaraassistant.app.update.ApkDownloadResult
import com.aqaraassistant.app.update.AppUpdateChecker
import com.aqaraassistant.app.update.AppUpdateFlowTransitions
import com.aqaraassistant.app.update.AppUpdateFlowUiState
import com.aqaraassistant.app.update.AppUpdateManifest
import com.aqaraassistant.app.update.UpdateAvailability
import com.aqaraassistant.app.update.UpdateCheckResult
import android.net.Uri
import com.aqaraassistant.app.storage.AppLanguagePreference
import com.aqaraassistant.designsystem.V3Orb
import com.aqaraassistant.designsystem.V3OrbExpression
import com.aqaraassistant.designsystem.V3OrbMode
import androidx.core.content.FileProvider
import com.aqaraassistant.app.security.ProviderSecretStore
import com.aqaraassistant.app.BuildConfig
import com.aqaraassistant.app.R
import com.aqaraassistant.app.settings.V3CredentialStatus
import com.aqaraassistant.app.settings.V3SettingsScreen
import com.aqaraassistant.app.settings.V3SettingsUiState
import com.aqaraassistant.app.storage.AiAutomationRule
import com.aqaraassistant.app.storage.AiAutomationStore
import com.aqaraassistant.app.storage.AiCustomScene
import com.aqaraassistant.app.storage.AiSceneAction
import com.aqaraassistant.app.storage.HiddenDeviceRecord
import com.aqaraassistant.app.storage.LocalPreferencesStore
import com.aqaraassistant.app.storage.MemoryGraphStore
import com.aqaraassistant.app.storage.MemoryGraphTriple
import com.aqaraassistant.app.storage.ThemePreference
import com.aqaraassistant.app.storage.VoiceCallProvider
import com.aqaraassistant.app.storage.VoicePreferences
import com.aqaraassistant.app.storage.VoiceSttProvider
import com.aqaraassistant.app.storage.VoiceTtsProvider
import com.aqaraassistant.app.voice.AndroidPcmMicrophone
import com.aqaraassistant.app.voice.AndroidPcmPlayback
import com.aqaraassistant.app.voice.OnDeviceSpeechCollector
import com.aqaraassistant.app.voice.VoiceStartDecision
import com.aqaraassistant.app.voice.decideVoiceStart
import com.aqaraassistant.app.voice.voiceStatusForDisplay
import com.aqaraassistant.designsystem.LocalV3Glass
import com.aqaraassistant.designsystem.V3Destination
import com.aqaraassistant.designsystem.V3GlassPalette
import com.aqaraassistant.llm.LlmEvent
import com.aqaraassistant.llm.LlmException
import com.aqaraassistant.llm.LlmFinishReason
import com.aqaraassistant.llm.LlmGateway
import com.aqaraassistant.llm.LlmMessage
import com.aqaraassistant.llm.LlmRequest
import com.aqaraassistant.llm.LlmToolDefinition
import com.aqaraassistant.llm.LlmToolProposal
import com.aqaraassistant.voice.DeviceExecutor
import com.aqaraassistant.voice.DeviceOutcome
import com.aqaraassistant.voice.DoubaoRealtimeAsr
import com.aqaraassistant.voice.DoubaoStreamingTts
import com.aqaraassistant.voice.ModelBestAudioCodec
import com.aqaraassistant.voice.ModelBestModelCatalog
import com.aqaraassistant.voice.ModelBestRealtimeClient
import com.aqaraassistant.voice.ModelBestRealtimeConfig
import com.aqaraassistant.voice.ModelBestRealtimeEvent
import com.aqaraassistant.voice.ModelBestRealtimeSession
import com.aqaraassistant.voice.ModelBestRealtimeStt
import com.aqaraassistant.voice.ModelBestStreamingTts
import com.aqaraassistant.voice.RetryingStreamingTts
import com.aqaraassistant.voice.VoiceResolutionException
import com.aqaraassistant.voice.VoiceResolutionFailure
import com.aqaraassistant.voice.StreamingStt
import com.aqaraassistant.voice.StreamingTts
import com.aqaraassistant.voice.AudioFrame
import com.aqaraassistant.voice.HoldToTalkAsrPolicy
import com.aqaraassistant.voice.HoldToTalkCapture
import com.aqaraassistant.voice.HoldToTalkEngine
import com.aqaraassistant.voice.HoldToTalkPlan
import com.aqaraassistant.voice.LoadedTextModel
import com.aqaraassistant.voice.Pcm16Capture
import com.aqaraassistant.voice.Transcript
import com.aqaraassistant.voice.VoiceHost
import com.aqaraassistant.voice.VoiceResolution
import com.aqaraassistant.voice.VoiceResolver
import com.aqaraassistant.voice.VoiceState
import com.aqaraassistant.app.voice.VoiceDiagnosticLogger
import com.aqaraassistant.app.assist.AssistPostSpeakIdleGate
import com.aqaraassistant.app.assist.AssistVoiceLoopPolicy
import com.aqaraassistant.app.assist.AssistVoicePhase
import com.aqaraassistant.app.voice.VoiceDismissMatcher
import com.aqaraassistant.app.voice.VoiceSpeechActivity
import com.aqaraassistant.app.voice.voiceCallPresentation
import com.aqaraassistant.app.proactive.toCard
import com.aqaraassistant.app.proactive.runtime.ProactiveRuntimeHooks
import host.LocalExecutionAttempt
import host.LocalExecutionHistory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Base64
import mcp.AqaraCatalogHome
import mcp.AqaraCatalogId
import mcp.AqaraCatalogProblem
import mcp.AqaraCatalogResult
import mcp.AqaraCatalogScene
import mcp.AqaraCatalogSnapshot
import mcp.AqaraDeviceController
import mcp.AqaraDeviceEndpoint
import mcp.AqaraDeviceStatus
import mcp.AqaraHomeCatalog
import mcp.AqaraMcp
import mcp.AqaraPower
import mcp.AqaraSceneCatalogResult
import mcp.McpCredentialProvider
import mcp.SdkMcpSessionFactory
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.isActive

/** M2-M5 connection & UI state. Secret values never enter UI state or any LLM context. */
data class V3LocalHomeState(
    val home: V3HomeUiState = V3HomeUiState(),
    val aqara: V3CredentialStatus = V3CredentialStatus.NotConfigured,
    val textModelProfiles: List<TextModelProfile> = emptyList(),
    val activeTextModelId: String? = null,
    val textModelStatusById: Map<String, V3CredentialStatus> = emptyMap(),
    val appLanguage: AppLanguagePreference = AppLanguagePreference.System,
    val autoUpdateEnabled: Boolean = true,
    val updateManifestUrl: String = AppUpdateManifest.DEFAULT_MANIFEST_URL,
    val updateMessage: String? = null,
    val pendingUpdate: AppUpdateManifest? = null,
    val amapWebKeyConfigured: Boolean = false,
    val voiceStt: V3CredentialStatus = V3CredentialStatus.NotConfigured,
    val voiceTts: V3CredentialStatus = V3CredentialStatus.NotConfigured,
    val voiceModelBest: V3CredentialStatus = V3CredentialStatus.NotConfigured,
    val voicePrefs: VoicePreferences = VoicePreferences(),
    val modelBestRealtimeModels: List<String> = emptyList(),
    val modelBestModelsHint: String? = null,
    val modelBestModelsBusy: Boolean = false,
    val proactivePrefs: com.aqaraassistant.app.proactive.ProactiveIntelligencePrefs =
        com.aqaraassistant.app.proactive.ProactiveIntelligencePrefs(),
    val voiceTestHint: String? = null,
    val hiddenDevices: List<HiddenDeviceRecord> = emptyList(),
    val connectionHint: String? = null,
    val loading: Boolean = false,
    val savingAqara: Boolean = false,
    val aqaraHomeChoices: List<AqaraCatalogHome> = emptyList(),
    val assistantMode: V3AssistantMode = V3AssistantMode.Idle,
    val assistantText: String? = null,
    val assistantHint: String? = null,
    val customMcpServers: List<com.aqaraassistant.app.custommcp.CustomMcpServerProfile> = emptyList(),
    val customMcpBusyId: String? = null,
    val customMcpMessages: Map<String, String> = emptyMap(),
    val customMcpDiscovered: Map<String, List<com.aqaraassistant.app.custommcp.CustomMcpDiscoveredTool>> = emptyMap(),
    val customMcpSecretConfigured: Set<String> = emptySet(),
    val updateBannerDismissed: Boolean = false,
    val updateFlow: AppUpdateFlowUiState = AppUpdateFlowUiState.Idle,
    val modelRunMode: ModelRunMode = ModelRunMode.CLOUD,
    val hybridAllowCloudFallback: Boolean = false,
    val localModelUseMirror: Boolean = true,
    val localPartialGpu: Boolean = false,
    val localModelUseGpu: Boolean = false,
) {
    override fun toString() = "V3LocalHomeState(redacted)"
}

class V3LocalHomeModel(application: Application) : AndroidViewModel(application) {
    private val secrets = ProviderSecretStore(application)
    private val prefs = LocalPreferencesStore(application)
    private val aiStore = AiAutomationStore(application)
    private val memoryGraph = MemoryGraphStore(application)
    private val aiScenesMutable = MutableStateFlow(aiStore.scenes())
    internal val aiScenes = aiScenesMutable.asStateFlow()
    private val aiAutomationsMutable = MutableStateFlow(aiStore.automations())
    internal val aiAutomations = aiAutomationsMutable.asStateFlow()
    private val aiSceneFeedbackMutable = MutableStateFlow<String?>(null)
    internal val aiSceneFeedback = aiSceneFeedbackMutable.asStateFlow()
    private val memoryTriplesMutable = MutableStateFlow(memoryGraph.triples())
    internal val memoryTriples = memoryTriplesMutable.asStateFlow()
    private val localAutomationStore = AutomationRuleStore(application)
    private val localAutomationsMutable = MutableStateFlow(localAutomationStore.rules())
    internal val localAutomations = localAutomationsMutable.asStateFlow()
    private val operationLogStore = com.aqaraassistant.app.proactive.OperationLogStore(application)
    private val deviceCalendarReader = DeviceCalendarReader(application)
    private val proactiveStateStore = com.aqaraassistant.app.proactive.ProactiveStateStore(application)
    private val proactiveCardsMutable = MutableStateFlow<List<com.aqaraassistant.app.proactive.ProactiveRecommendationCard>>(emptyList())
    internal val proactiveCards = proactiveCardsMutable.asStateFlow()
    private val phoneAutoDraftMutable = MutableStateFlow<AutomationAiDraft?>(null)
    internal val phoneAutoDraft = phoneAutoDraftMutable.asStateFlow()
    private val sensorAutoDraftMutable = MutableStateFlow<AutomationAiDraft?>(null)
    internal val sensorAutoDraft = sensorAutoDraftMutable.asStateFlow()
    private val automationEditorDraftMutable = MutableStateFlow<com.aqaraassistant.app.automation.AutomationEditorDraft?>(null)
    internal val automationEditorDraft = automationEditorDraftMutable.asStateFlow()
    private val automationEditorIsEditMutable = MutableStateFlow(false)
    internal val automationEditorIsEdit = automationEditorIsEditMutable.asStateFlow()
    private val phoneAutoBusyMutable = MutableStateFlow(false)
    internal val phoneAutoBusy = phoneAutoBusyMutable.asStateFlow()
    private val sensorAutoBusyMutable = MutableStateFlow(false)
    internal val sensorAutoBusy = sensorAutoBusyMutable.asStateFlow()
    private val aiSceneDraftMutable = MutableStateFlow<AiSceneDraft?>(null)
    internal val aiSceneDraft = aiSceneDraftMutable.asStateFlow()
    private val aiSceneBusyMutable = MutableStateFlow(false)
    internal val aiSceneBusy = aiSceneBusyMutable.asStateFlow()
    private val homeLocationResolver by lazy {
        HomeLocationResolver(getApplication(), prefs)
    }
    private val homeLocationMutable = MutableStateFlow<HomeLocationChip>(HomeLocationChip.Locating)
    internal val homeLocation = homeLocationMutable.asStateFlow()
    private val mutable = MutableStateFlow(
        V3LocalHomeState(
            voicePrefs = prefs.voicePreferences(),
            proactivePrefs = prefs.proactiveIntelligencePrefs(),
            hiddenDevices = prefs.hiddenDevices(),
            modelRunMode = prefs.modelRunMode(),
            hybridAllowCloudFallback = prefs.hybridAllowCloudFallback(),
            localModelUseMirror = prefs.localModelUseMirror(),
            localPartialGpu = prefs.localPartialGpu(),
            localModelUseGpu = prefs.localModelUseGpu(),
        ),
    )
    val state = mutable.asStateFlow()
    private val localModelManager = LocalModelManager(application)
    internal val localModelsState = localModelManager.snapshot

    private var latestSnapshot: AqaraCatalogSnapshot? = null
    private var syncedScenes: List<AqaraCatalogScene> = emptyList()
    private val sceneById = mutableMapOf<String, AqaraCatalogScene>()
    private var deviceBindings = emptyMap<String, DeviceBinding>()
    private val endpointIdByKey = mutableMapOf<String, String>()
    private val deviceStatusesByKey = mutableMapOf<String, AqaraDeviceStatus>()
    /** Device key → (desired power, deadline ms) while waiting for cloud readback to catch up. */
    private val pendingPowerWriteByKey = mutableMapOf<String, Pair<AqaraPower, Long>>()
    private val busyKeys = mutableSetOf<String>()
    @Volatile private var lastStatusSyncAtMs = 0L
    @Volatile private var homeNeedsStatusRefresh = false

    private var refresh: Job? = null
    private var deviceSyncJob: Job? = null
    private var sceneProbeJob: Job? = null
    private var sceneRunJob: Job? = null
    private var sceneProbeEpoch = 0L
    private val sceneShape = MutableStateFlow<V3SceneUiState>(V3SceneUiState.AwaitingCatalog)
    internal val sceneShapeStatus = sceneShape.asStateFlow()

    private var aqaraChange: Job? = null
    private var textModelChange: Job? = null
    private val localOperations = LocalModelOperations(viewModelScope)
    @Volatile private var voiceCallNeedsGreeting = false
    private var updateJob: Job? = null
    private var updateDownloadJob: Job? = null
    @Volatile private var stagedInstallApk: java.io.File? = null
    private var assistantTurn: Job? = null
    private var autoSpeakJob: Job? = null
    private var voiceTestJob: Job? = null
    private var silenceAutoSubmitJob: Job? = null
    private var listenIdleJob: Job? = null
    private var listenIdleTurnId: Long? = null
    private var listenIdleEpoch = 0
    @Volatile private var voiceEndAfterDismiss = false
    private val voiceChanges = mutableMapOf<String, Job>()

    private val lightMutable = MutableStateFlow<V3LightPowerUi?>(null)
    internal val lightState = lightMutable.asStateFlow()
    private val historyMutable = MutableStateFlow(LocalExecutionHistory())
    internal val executionHistory = historyMutable.asStateFlow()

    private val chatIdGen = AtomicLong(1L)
    private val chatMutable = MutableStateFlow<List<V3ChatMessage>>(emptyList())
    internal val chatMessages = chatMutable.asStateFlow()

    // Hold-to-talk STT state for integrated chat input box
    private val holdActiveMutable = MutableStateFlow(false)
    internal val holdToTalkActive = holdActiveMutable.asStateFlow()
    private val holdTranscriptMutable = MutableStateFlow<String?>(null)
    internal val holdToTalkTranscript = holdTranscriptMutable.asStateFlow()
    private var holdStopInput: (() -> Unit)? = null
    private var holdJob: Job? = null
    private var holdPostReleaseWatchdog: Job? = null
    private val holdReleaseRequested = java.util.concurrent.atomic.AtomicBoolean(false)

    // Continuous bidirectional Voice Call state
    private val voiceCallActiveMutable = MutableStateFlow(false)
    internal val voiceCallMode = voiceCallActiveMutable.asStateFlow()
    private val voiceUserCaptionMutable = MutableStateFlow<String?>(null)
    internal val voiceUserCaption = voiceUserCaptionMutable.asStateFlow()
    private val voiceReplyCaptionMutable = MutableStateFlow<String?>(null)
    internal val voiceReplyCaption = voiceReplyCaptionMutable.asStateFlow()

    // Home page in-place Gemini glowing voice bar state (never leaves Home)
    private val homeBarActiveMutable = MutableStateFlow(false)
    internal val homeBarActive = homeBarActiveMutable.asStateFlow()
    private val homeBarStatusMutable = MutableStateFlow<String?>(null)
    internal val homeBarStatus = homeBarStatusMutable.asStateFlow()
    private val homeBarTranscriptMutable = MutableStateFlow<String?>(null)
    internal val homeBarTranscript = homeBarTranscriptMutable.asStateFlow()
    private var homeVoiceJob: Job? = null
    private var homeSilenceJob: Job? = null
    private var homeStopInput: (() -> Unit)? = null
    private var homePostReleaseWatchdog: Job? = null
    private var homeBarClearHintJob: Job? = null
    private val homeReleaseRequested = java.util.concurrent.atomic.AtomicBoolean(false)

    // Floating AssistActivity overlay (dedicated voice loop + UI state)
    @Volatile private var assistOverlayForeground = false
    internal val assistOverlayActiveMutable = MutableStateFlow(false)
    internal val assistOverlayActive = assistOverlayActiveMutable.asStateFlow()
    private val assistPhaseMutable = MutableStateFlow(AssistVoicePhase.Idle)
    internal val assistPhase = assistPhaseMutable.asStateFlow()
    private val assistCaptionMutable = MutableStateFlow<String?>(null)
    internal val assistCaption = assistCaptionMutable.asStateFlow()
    private val assistReplyMutable = MutableStateFlow<String?>(null)
    internal val assistReply = assistReplyMutable.asStateFlow()
    private val assistShouldCloseMutable = MutableStateFlow(false)
    internal val assistShouldClose = assistShouldCloseMutable.asStateFlow()
    private var assistVoiceJob: Job? = null
    private var assistSilenceJob: Job? = null
    private var assistIdleExitJob: Job? = null
    private var assistStopInput: (() -> Unit)? = null
    private val assistPostSpeakIdleGate = AssistPostSpeakIdleGate()

    @Volatile private var foreground = false
    private val azMicrophone = AndroidPcmMicrophone(application) { foreground }
    private val azPlayback = AndroidPcmPlayback()
    private val onDeviceSpeechCollector = OnDeviceSpeechCollector(application)
    private val realtimeAsr = DoubaoRealtimeAsr { localSpeechKey(VOICE_STT) }
    @Volatile private var standardVoiceOnDeviceStop: MutableStateFlow<Boolean>? = null
    private val unifiedStt = StreamingStt { micFrames ->
        when (state.value.voicePrefs.sttProvider) {
            VoiceSttProvider.ON_DEVICE -> {
                val stopSignal = standardVoiceOnDeviceStop ?: MutableStateFlow(false)
                onDeviceSpeechCollector.recognize(stopSignal)
            }
            VoiceSttProvider.MODELBEST -> kotlinx.coroutines.flow.flow<Transcript> {
                error("面壁实时通话不提供可靠原文转写，请手动选择豆包或手机系统识别。")
            }
            VoiceSttProvider.DOUBAO -> realtimeAsr.recognize(micFrames)
        }
    }
    private val dynamicTts = StreamingTts { text ->
        val p = state.value.voicePrefs
        val inner: StreamingTts = if (p.ttsProvider == VoiceTtsProvider.MODELBEST) {
            ModelBestStreamingTts(
                keys = { localSpeechKey(VOICE_MODELBEST) },
                model = p.modelBestTtsModel,
                stylePrefix = p.modelBestTtsStyle,
            )
        } else {
            DoubaoStreamingTts(
                endpoint = DoubaoStreamingTts.OFFICIAL_ENDPOINT,
                speaker = p.speakerId,
            ) { localSpeechKey(VOICE_TTS) }
        }
        RetryingStreamingTts(inner).synthesize(text)
    }
    private val azVoice = VoiceHost(
        scope = viewModelScope,
        stt = unifiedStt,
        tts = dynamicTts,
        resolver = VoiceResolver { heard -> resolveVoiceTurn(heard) },
        executor = DeviceExecutor { DeviceOutcome.REJECTED },
        output = azPlayback,
        onDiagnostic = { android.util.Log.i("AqaraPerformance", it) },
    )
    private val realtimeVoiceStateMutable = MutableStateFlow<VoiceState>(VoiceState.Idle)
    private val realtimeTurnSeq = AtomicLong(10_000L)
    private var modelBestRealtimeJob: Job? = null
    @Volatile private var modelBestRealtimeSession: ModelBestRealtimeSession? = null
    @Volatile private var modelBestPlaybackSession: com.aqaraassistant.voice.PlaybackOutput.Session? = null
    internal val voiceState: StateFlow<VoiceState> = combine(
        azVoice.state,
        realtimeVoiceStateMutable,
    ) { hostState, rtState ->
        if (state.value.voicePrefs.callProvider != VoiceCallProvider.PIPELINE) rtState else hostState
    }.stateIn(viewModelScope, SharingStarted.Eagerly, VoiceState.Idle)
    private val showVoice = MutableStateFlow(false)
    internal val voiceVisible = showVoice.asStateFlow()
    private val micFinished = MutableStateFlow(false)
    internal val voiceInputFinished = micFinished.asStateFlow()
    private var micStopInput: (() -> Unit)? = null
    private var voicePrepare: Job? = null
    private var voiceStartEpoch = 0L
    private val preparingVoice = MutableStateFlow(false)
    internal val voicePreparing = preparingVoice.asStateFlow()
    private val sessionHydration = CompletableDeferred<Unit>()
    private var lightJob: Job? = null
    private var writeJob: Job? = null
    private val customMcpSchemaMap = mutableMapOf<String, kotlinx.serialization.json.JsonObject>()
    private val aqaraMcpChatRuntime = AqaraMcpChatRuntime()
    private var customMcpJob: Job? = null
    private val pendingToolConfirmationMutable = MutableStateFlow<PendingConfirmation?>(null)
    internal val pendingToolConfirmation = pendingToolConfirmationMutable.asStateFlow()
    private val activeToolStatusMutable = MutableStateFlow<String?>(null)
    internal val activeToolStatus = activeToolStatusMutable.asStateFlow()
    private val lastAgentTracesMutable = MutableStateFlow<List<AgentStepTrace>>(emptyList())
    internal val lastAgentTraces = lastAgentTracesMutable.asStateFlow()

    private data class DeviceBinding(
        val key: String,
        val stableId: String,
        val catalogId: AqaraCatalogId,
        val deviceName: String,
        val endpointName: String,
        val deviceType: String,
        val roomName: String,
        val kind: V3HomeDeviceKind,
        val switchable: Boolean,
        val isLight: Boolean,
    ) {
        override fun toString() = "DeviceBinding(redacted)"
    }

    fun setForeground(active: Boolean) {
        foreground = active
        if (active) restoreLocalModel() else localPreparation?.cancel()
        if (!active && !assistOverlayForeground) {
            closeSceneShape()
            clearLight()
            cancelHoldToTalk()
            cancelAssistant()
        }
    }

    internal fun setAssistOverlayForeground(active: Boolean) {
        assistOverlayForeground = active
        assistOverlayActiveMutable.value = active
        if (!active) {
            stopAssistFloatingVoice()
        }
    }

    private suspend fun localSpeechKey(provider: String): String? = withContext(Dispatchers.IO) {
        (secrets.load(provider) as? ProviderSecretStore.ReadResult.Available)?.value
    }

    internal fun hasMicrophonePermission(): Boolean =
        getApplication<Application>().checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    internal suspend fun awaitSessionHydration() {
        sessionHydration.await()
    }

    private fun holdSttStatus(snapshot: V3LocalHomeState): V3CredentialStatus = when (snapshot.voicePrefs.sttProvider) {
        VoiceSttProvider.DOUBAO -> snapshot.voiceStt
        VoiceSttProvider.MODELBEST -> V3CredentialStatus.NotConfigured
        VoiceSttProvider.ON_DEVICE -> if (systemSpeechRecognizerAvailable()) V3CredentialStatus.Verified
            else V3CredentialStatus.NotConfigured
    }

    private fun effectiveSttStatus(snapshot: V3LocalHomeState): V3CredentialStatus = when {
        snapshot.voicePrefs.callProvider != VoiceCallProvider.PIPELINE -> snapshot.voiceModelBest
        else -> holdSttStatus(snapshot)
    }

    private fun effectiveTtsStatus(snapshot: V3LocalHomeState): V3CredentialStatus = when {
        snapshot.voicePrefs.callProvider != VoiceCallProvider.PIPELINE -> snapshot.voiceModelBest
        snapshot.voicePrefs.ttsProvider == VoiceTtsProvider.MODELBEST -> snapshot.voiceModelBest
        else -> snapshot.voiceTts
    }

    private fun isCurrentSttUsable(): Boolean =
        holdSttStatus(state.value) in usableVoiceCredentials

    private fun isCurrentTtsUsable(): Boolean =
        effectiveTtsStatus(state.value) in usableVoiceCredentials

    private fun resolveModelBestSttModelId(prefsSnapshot: VoicePreferences): String {
        val discovered = state.value.modelBestRealtimeModels
        val preferred = if (prefsSnapshot.callProvider == VoiceCallProvider.MODELBEST_REALTIME_O5) {
            prefsSnapshot.modelBestRealtimeModel
        } else {
            prefsSnapshot.modelBestRealtimeO45Model
        }
        if (discovered.isEmpty() || preferred in discovered) return preferred
        return discovered.firstOrNull { !ModelBestModelCatalog.isO5ModelId(it) } ?: discovered.first()
    }

    private suspend fun resolveVerifiedModelBestSttModelId(): String {
        val snapshot = state.value
        val prefsSnapshot = snapshot.voicePrefs
        val fallback = resolveModelBestSttModelId(prefsSnapshot)
        if (snapshot.modelBestRealtimeModels.isNotEmpty()) {
            return fallback
        }
        val apiKey = localSpeechKey(VOICE_MODELBEST)?.trim().orEmpty()
        if (apiKey.isEmpty()) return fallback
        val discovered = kotlinx.coroutines.withTimeoutOrNull(4_000L) {
            ModelBestModelCatalog().fetchAvailableModels(apiKey).getOrNull()
        } ?: return fallback
        if (discovered.realtimeIds.isEmpty()) return fallback
        val isO5Preferred = prefsSnapshot.callProvider == VoiceCallProvider.MODELBEST_REALTIME_O5
        val resolved = if (fallback in discovered.allIds) {
            fallback
        } else if (isO5Preferred) {
            discovered.preferredO5Id ?: discovered.realtimeIds.first()
        } else {
            discovered.preferredO45Id ?: discovered.realtimeIds.first()
        }
        val updatedPrefs = prefs.updateVoicePreferences { p ->
            if (ModelBestModelCatalog.isO5ModelId(resolved)) p.copy(modelBestRealtimeModel = resolved)
            else p.copy(modelBestRealtimeO45Model = resolved)
        }
        mutable.update {
            it.copy(
                voicePrefs = updatedPrefs,
                modelBestRealtimeModels = discovered.realtimeIds,
                modelBestModelsHint = "已自动发现实时模型：${discovered.realtimeIds.joinToString("、")}",
            )
        }
        return resolved
    }

    private data class AsrAttempt(
        val plan: HoldToTalkPlan,
        val meter: Pcm16Capture.Meter?,
        val startedAtMs: Long,
        val flow: kotlinx.coroutines.flow.Flow<Transcript>,
    )

    private fun currentHoldPlan(): HoldToTalkPlan {
        val spec = localModelManager.activeModelSpec()
        val selected = when (state.value.voicePrefs.sttProvider) {
            VoiceSttProvider.DOUBAO -> HoldToTalkEngine.DOUBAO
            VoiceSttProvider.MODELBEST -> HoldToTalkEngine.MODELBEST_OMNI
            VoiceSttProvider.ON_DEVICE -> HoldToTalkEngine.SYSTEM
        }
        return HoldToTalkAsrPolicy.plan(
            selected = selected,
            loadedModel = LoadedTextModel(
                displayName = spec?.displayName,
                family = spec?.family,
                // 端侧 llama.cpp 没有音频编码器，也不会加载 mmproj / audio projector。
                supportsAudio = false,
            ),
            systemAvailable = systemSpeechRecognizerAvailable(),
            doubaoReady = state.value.voiceStt in usableVoiceCredentials,
        )
    }

    private fun systemSpeechRecognizerAvailable(): Boolean = try {
        SpeechRecognizer.isRecognitionAvailable(getApplication()) ||
            SpeechRecognizer.isOnDeviceRecognitionAvailable(getApplication())
    } catch (_: RuntimeException) {
        false
    }

    private fun holdEngineReady(engine: HoldToTalkEngine): Boolean =
        HoldToTalkAsrPolicy.canStart(
            HoldToTalkPlan(engine, null, null, "selected"),
            systemAvailable = systemSpeechRecognizerAvailable(),
            doubaoReady = state.value.voiceStt in usableVoiceCredentials,
        )

    private fun openAsrAttempt(
        plan: HoldToTalkPlan = currentHoldPlan(),
        onStopRegistered: (() -> Unit) -> Unit,
    ): AsrAttempt {
        val meter = if (
            plan.engine == HoldToTalkEngine.DOUBAO || plan.engine == HoldToTalkEngine.MODELBEST_OMNI
        ) {
            Pcm16Capture.Meter()
        } else {
            null
        }
        val flow = when (plan.engine) {
            HoldToTalkEngine.SYSTEM -> {
                val stopFlag = MutableStateFlow(false)
                onStopRegistered { stopFlag.value = true }
                onDeviceSpeechCollector.recognize(stopFlag)
            }
            HoldToTalkEngine.MODELBEST_OMNI -> error("请先明确选择独立语音识别引擎。")
            HoldToTalkEngine.DOUBAO -> {
                val turn = azMicrophone.newTurn()
                onStopRegistered { turn.finishInput() }
                DoubaoRealtimeAsr { localSpeechKey(VOICE_STT) }.recognize(meteredFrames(turn.frames, meter))
            }
        }
        return AsrAttempt(plan, meter, SystemClock.elapsedRealtime(), flow)
    }

    private fun meteredFrames(
        frames: kotlinx.coroutines.flow.Flow<AudioFrame>,
        meter: Pcm16Capture.Meter?,
    ): kotlinx.coroutines.flow.Flow<AudioFrame> =
        if (meter == null) frames else frames.onEach { meter.accept(it.bytes) }

    private fun captureOf(attempt: AsrAttempt, nowMs: Long = SystemClock.elapsedRealtime()): HoldToTalkCapture =
        HoldToTalkCapture(
            pcm = attempt.meter?.snapshot(),
            holdDurationMs = (nowMs - attempt.startedAtMs).coerceAtLeast(0L),
            recognizerPeakRms = if (attempt.plan.engine == HoldToTalkEngine.SYSTEM) {
                onDeviceSpeechCollector.peakRmsDb.takeIf { it.isFinite() }
            } else {
                null
            },
        )

    private fun logAsrAttempt(attempt: AsrAttempt?, transcript: String, error: String?) {
        if (attempt == null) return
        val outcome = when {
            transcript.isNotBlank() -> "ok"
            !error.isNullOrBlank() -> "error"
            else -> "empty"
        }
        VoiceDiagnosticLogger.logHoldToTalk(
            operationLogStore,
            HoldToTalkAsrPolicy.logLine(
                plan = attempt.plan,
                capture = captureOf(attempt),
                outcome = outcome,
                transcriptChars = transcript.length,
                detail = error,
            ),
        )
    }

    private fun emptyAsrHint(attempt: AsrAttempt?, error: String?): String {
        if (!error.isNullOrBlank()) return error.take(160)
        if (attempt == null) return "没有得到转写文字"
        return HoldToTalkAsrPolicy.explainEmpty(attempt.plan, captureOf(attempt))
    }

    private fun readinessInput(): AppReadinessInput {
        val snapshot = state.value
        val localLoaded = localModelsState.value.activeLoadedModelId != null
        val cloudStatus = AppSessionReadiness.activeTextStatus(
            snapshot.activeTextModelId,
            snapshot.textModelStatusById,
        )
        val hasCloud = snapshot.activeTextModelId != null &&
            snapshot.textModelProfiles.any { it.id == snapshot.activeTextModelId }
        val modeReady = snapshot.voicePrefs.callProvider != VoiceCallProvider.PIPELINE ||
            ModelRunModePolicy.isTextModelReadyForMode(
                mode = snapshot.modelRunMode,
                localModelLoaded = localLoaded,
                activeCloudStatus = cloudStatus,
                hasActiveCloudProfile = hasCloud,
                hybridAllowCloudFallback = snapshot.hybridAllowCloudFallback,
            )
        return AppReadinessInput(
            microphoneGranted = hasMicrophonePermission(),
            voiceStt = effectiveSttStatus(snapshot),
            voiceTts = effectiveTtsStatus(snapshot),
            activeTextModelStatus = cloudStatus,
            hasActiveTextModel = hasCloud,
            isLocalModelActiveAndLoaded = modeReady,
        )
    }

    private fun voiceAssistReady(): Boolean =
        AppSessionReadiness.evaluateVoiceAssist(readinessInput()).ready

    private fun voiceStartDecision(confirmed: Boolean, checkPreparing: Boolean): VoiceStartDecision =
        decideVoiceStart(
            confirmed = confirmed,
            foreground = foreground,
            micPermission = hasMicrophonePermission(),
            keyConfiguration = voiceAssistReady(),
            busy = voiceState.value.isVoiceRunning() || assistantTurn?.isActive == true ||
                voiceChanges.values.any { it.isActive } || (checkPreparing && voicePrepare?.isActive == true),
        )

    internal fun enterVoiceCall(autoStart: Boolean = true) {
        cancelHoldToTalk()
        voiceCallNeedsGreeting = true
        voiceCallActiveMutable.value = true
        voiceUserCaptionMutable.value = null
        voiceReplyCaptionMutable.value = null
        if (autoStart && hasMicrophonePermission() && voiceAssistReady()) {
            startVoice(confirmed = true)
        }
    }

    internal fun exitVoiceCall() {
        silenceAutoSubmitJob?.cancel()
        silenceAutoSubmitJob = null
        cancelListenIdleTimeout()
        listenIdleTurnId = null
        voiceEndAfterDismiss = false
        voiceCallActiveMutable.value = false
        voiceUserCaptionMutable.value = null
        voiceReplyCaptionMutable.value = null
        interruptVoice()
        showVoice.value = false
    }

    internal fun startVoice(confirmed: Boolean) {
        if (voiceStartDecision(confirmed, checkPreparing = true) != VoiceStartDecision.Ready) return
        val epoch = ++voiceStartEpoch
        preparingVoice.value = true
        voicePrepare = viewModelScope.launch {
            try {
                val snapshot = state.value
                val prefsSnapshot = snapshot.voicePrefs
                if (prefsSnapshot.callProvider != VoiceCallProvider.PIPELINE) {
                    val mbKey = localSpeechKey(VOICE_MODELBEST)
                    ensureActive()
                    if (voiceStartEpoch != epoch ||
                        voiceStartDecision(confirmed, checkPreparing = false) != VoiceStartDecision.Ready
                    ) return@launch
                    if (mbKey.isNullOrBlank()) {
                        showVoice.value = false
                        mutable.update { it.copy(assistantHint = "请先在「我的」填写面壁 ModelBest 语音 API Key。") }
                        return@launch
                    }
                    showVoice.value = true
                    voiceCallActiveMutable.value = true
                    mutable.update { it.copy(assistantText = null, assistantHint = null) }
                    startModelBestRealtimeCall(prefsSnapshot, mbKey)
                    return@launch
                }

                val sttKeyOk = when (prefsSnapshot.sttProvider) {
                    VoiceSttProvider.ON_DEVICE -> systemSpeechRecognizerAvailable()
                    VoiceSttProvider.DOUBAO -> !localSpeechKey(VOICE_STT).isNullOrBlank()
                    VoiceSttProvider.MODELBEST -> false
                }
                val ttsKeyOk = if (prefsSnapshot.ttsProvider == VoiceTtsProvider.MODELBEST) {
                    !localSpeechKey(VOICE_MODELBEST).isNullOrBlank()
                } else {
                    !localSpeechKey(VOICE_TTS).isNullOrBlank()
                }
                val modelOk = snapshot.isWorkModelReady(localModelsState.value.activeLoadedModelId != null)
                val credentialsAvailable = sttKeyOk && ttsKeyOk && modelOk
                ensureActive()
                if (voiceStartEpoch != epoch ||
                    voiceStartDecision(confirmed, checkPreparing = false) != VoiceStartDecision.Ready
                ) return@launch
                if (!credentialsAvailable) {
                    showVoice.value = false
                    mutable.update { it.copy(assistantHint = "本机语音或大模型凭证不可用，请到「我的」检查配置。") }
                    return@launch
                }
                micFinished.value = false
                showVoice.value = true
                voiceCallActiveMutable.value = true
                mutable.update { it.copy(assistantText = null, assistantHint = null) }
                if (voiceCallNeedsGreeting) {
                    voiceCallNeedsGreeting = false
                    speakBlocking(getApplication<Application>().getString(R.string.voice_greeting))
                }
                if (prefsSnapshot.sttProvider == VoiceSttProvider.ON_DEVICE) {
                    val stopSignal = MutableStateFlow(false)
                    standardVoiceOnDeviceStop = stopSignal
                    micStopInput = { stopSignal.value = true }
                    azVoice.start(emptyFlow())
                } else {
                    val turn = azMicrophone.newTurn()
                    micStopInput = { turn.finishInput() }
                    azVoice.start(turn.frames)
                }
            } finally {
                if (voiceStartEpoch == epoch) preparingVoice.value = false
            }
        }
    }

    private suspend fun buildOrLoadModelBestRefWavBase64(modelId: String, style: String, apiKey: String): String? =
        withContext(Dispatchers.IO) {
            val reference = com.aqaraassistant.voice.ModelBestVoiceReference
            val cacheFile = File(getApplication<Application>().filesDir, reference.cacheName(modelId, style))
            val atomic = android.util.AtomicFile(cacheFile)
            try {
                if (cacheFile.exists() && cacheFile.length() in 1L..128_044L) {
                    val cached = atomic.readFully()
                    if (reference.isUsable(cached)) {
                        return@withContext Base64.getEncoder().encodeToString(cached)
                    }
                }
                val tts = ModelBestStreamingTts(keys = { apiKey }, model = modelId, stylePrefix = style)
                val pcmOut = ByteArrayOutputStream()
                tts.synthesize("你好，我是智能家居语音助手。").collect { frame ->
                    val remaining = reference.MAX_PCM24K_BYTES - pcmOut.size()
                    val count = minOf(remaining, frame.bytes.size).let { it - it % 2 }
                    if (count > 0) pcmOut.write(frame.bytes, 0, count)
                }
                val wav16k = reference.fromPcm24k(pcmOut.toByteArray()) ?: return@withContext null
                coroutineContext.ensureActive()
                val output = atomic.startWrite()
                try {
                    output.write(wav16k)
                    atomic.finishWrite(output)
                } catch (e: Exception) {
                    atomic.failWrite(output)
                    throw e
                }
                Base64.getEncoder().encodeToString(wav16k)
            } catch (c: CancellationException) {
                throw c
            } catch (_: Exception) {
                null
            }
        }

    private fun buildModelBestFunctionTools(): List<JsonObject> {
        val selected = ToolSelector.selectToolsForPrompt(
            prompt = "灯光 开关 场景 查询 设备 状态 亮度 色温 自动化 记忆 时间 位置",
            allTools = smartHomeToolDefinitions(),
            isLocalModel = false,
            maxCloudTools = 14,
        )
        return selected.map { tool ->
            buildJsonObject {
                put("type", "function")
                put("function", buildJsonObject {
                    put("name", tool.name)
                    put("description", tool.description)
                    put("parameters", tool.inputSchema)
                })
            }
        }
    }

    private fun startModelBestRealtimeCall(prefsSnapshot: VoicePreferences, apiKey: String) {
        clearLightFocus()
        stopModelBestRealtimeCall()
        val isO5 = prefsSnapshot.callProvider == VoiceCallProvider.MODELBEST_REALTIME_O5
        val modelId = if (isO5) prefsSnapshot.modelBestRealtimeModel else prefsSnapshot.modelBestRealtimeO45Model
        val turnId = realtimeTurnSeq.incrementAndGet()
        realtimeVoiceStateMutable.value = VoiceState.Resolving(turnId)
        voiceReplyCaptionMutable.value = "正在连接面壁实时语音（$modelId）…"

        modelBestRealtimeJob = viewModelScope.launch {
            var micCollectJob: Job? = null
            var ownedSession: ModelBestRealtimeSession? = null
            var activePlayback: com.aqaraassistant.voice.PlaybackOutput.Session? = null
            var drainingPlayback: com.aqaraassistant.voice.PlaybackOutput.Session? = null
            var drainJob: Job? = null
            try {
                var effectiveModelId = modelId
                var effectiveIsO5 = isO5
                val cachedList = state.value.modelBestRealtimeModels
                if (cachedList.isEmpty()) {
                    val discovered = kotlinx.coroutines.withTimeoutOrNull(5_000L) {
                        ModelBestModelCatalog().fetchAvailableModels(apiKey).getOrNull()
                    }
                    if (discovered != null && discovered.realtimeIds.isNotEmpty()) {
                        val picked = if (effectiveModelId in discovered.allIds) {
                            effectiveModelId
                        } else if (isO5) {
                            discovered.preferredO5Id ?: discovered.realtimeIds.first()
                        } else {
                            discovered.preferredO45Id ?: discovered.realtimeIds.first()
                        }
                        effectiveModelId = picked
                        effectiveIsO5 = ModelBestModelCatalog.isO5ModelId(picked)
                        val updatedPrefs = prefs.updateVoicePreferences { p ->
                            if (isO5) p.copy(modelBestRealtimeModel = picked)
                            else p.copy(modelBestRealtimeO45Model = picked)
                        }
                        mutable.update {
                            it.copy(
                                voicePrefs = updatedPrefs,
                                modelBestRealtimeModels = discovered.realtimeIds,
                                modelBestModelsHint = "已自动发现实时模型：${discovered.realtimeIds.joinToString("、")}",
                            )
                        }
                    }
                } else if (effectiveModelId !in cachedList) {
                    val picked = if (isO5) {
                        cachedList.firstOrNull { ModelBestModelCatalog.isO5ModelId(it) } ?: cachedList.first()
                    } else {
                        cachedList.firstOrNull { !ModelBestModelCatalog.isO5ModelId(it) } ?: cachedList.first()
                    }
                    effectiveModelId = picked
                    effectiveIsO5 = ModelBestModelCatalog.isO5ModelId(picked)
                }

                voiceReplyCaptionMutable.value = "正在连接面壁实时语音（$effectiveModelId）…"
                // O4.5 uses a stable reference too; the client converts the validated
                // canonical WAV to the raw float32 PCM required by its own protocol.
                val referenceStyle = if (!effectiveIsO5 && prefsSnapshot.modelBestTtsStyle.isBlank()) {
                    "(温柔、语速平缓)"
                } else prefsSnapshot.modelBestTtsStyle
                voiceReplyCaptionMutable.value = "正在准备固定参考音色…"
                val refWavB64 = kotlinx.coroutines.withTimeoutOrNull(25_000L) {
                    buildOrLoadModelBestRefWavBase64(prefsSnapshot.modelBestTtsModel, referenceStyle, apiKey)
                } ?: error("面壁参考音色未准备好，请重连，或选择标准通话管线与固定豆包音色。")
                val client = ModelBestRealtimeClient { apiKey }
                val realtimeTools = if (effectiveIsO5) buildModelBestFunctionTools() else emptyList()
                val realtimeAllowedTools = realtimeTools.mapNotNull { definition ->
                    ((definition["function"] as? JsonObject)?.get("name") as? JsonPrimitive)?.content
                }.toSet()
                val config = ModelBestRealtimeConfig(
                    model = effectiveModelId,
                    fcDuplex = effectiveIsO5,
                    systemPrompt = (if (effectiveIsO5) buildCompactLocalHomeContextPrompt()
                        else "本通话没有设备工具。涉及查状态或控制时，请提示切换到标准语音或 O5，严禁声称已执行。") +
                        "\n请用自然简短的口语回复。" +
                        if (effectiveIsO5) "" else "保持参考音色，语速适中、语调平稳、情绪温和；完整读出回答，不要突然改换声线或大声喊叫。",
                    tools = realtimeTools,
                    ttsPromptAudioWav16kBase64 = refWavB64,
                )
                val session = client.connect(config)
                ownedSession = session
                modelBestRealtimeSession = session
                val replyBuffer = StringBuilder()
                var pendingUserTranscript: String? = null
                var committedUserTranscript: String? = null
                var committedLightTurn: LightDispatch? = null
                var suppressInterruptedAudio = false
                val playbackInProgress = java.util.concurrent.atomic.AtomicBoolean(false)
                var receivedPcmBytes = 0L

                // Only provider-supplied user text is saved; never invent a transcript
                // when the native realtime model sends an audio-only/listen event.
                fun commitUserTranscript() {
                    val text = pendingUserTranscript?.takeIf { it.isNotBlank() } ?: return
                    pendingUserTranscript = null
                    if (committedUserTranscript == null) {
                        committedUserTranscript = text
                        if (effectiveIsO5) committedLightTurn = prepareLightTurn(text)
                        appendChat(V3ChatRole.User, text)
                    }
                }

                suspend fun ensurePlayback(): com.aqaraassistant.voice.PlaybackOutput.Session {
                    val existing = activePlayback
                    if (existing != null && modelBestPlaybackSession === existing) return existing
                    existing?.abort()
                    if (!effectiveIsO5) {
                        // Never cancel a normally completed O4.5 interval just because
                        // the next interval is already arriving over the network.
                        drainJob?.join()
                    } else {
                        drainingPlayback?.abort()
                    }
                    drainingPlayback = null
                    return azPlayback.open().also {
                        activePlayback = it
                        modelBestPlaybackSession = it
                    }
                }

                session.events.collect { ev ->
                    when (ev) {
                        is ModelBestRealtimeEvent.Queued -> {
                            voiceReplyCaptionMutable.value = ev.position?.let { "实时通道排队中（第 $it 位）…" } ?: "实时通道排队中…"
                        }
                        ModelBestRealtimeEvent.Ready -> {
                            voiceReplyCaptionMutable.value = "已接通面壁实时语音，直接说话即可"
                            realtimeVoiceStateMutable.value = VoiceState.Listening(turnId)
                            if (micCollectJob?.isActive != true) {
                                val turn = azMicrophone.newTurn(continuous = true, echoCancellation = !effectiveIsO5)
                                micStopInput = { turn.finishInput() }
                                micCollectJob = launch(Dispatchers.IO) {
                                    try {
                                        turn.frames.collect { frame ->
                                            // If the user disabled voice interruption, suppress
                                            // speaker leakage but keep duplex input cadence alive.
                                            val bytes = if (!effectiveIsO5 && playbackInProgress.get() &&
                                                !prefsSnapshot.allowInterrupt
                                            ) ByteArray(frame.bytes.size) else frame.bytes
                                            session.sendAudioPcm16k(bytes)
                                        }
                                        // A real-time session must not silently lose its microphone.
                                        error("Continuous microphone ended")
                                    } catch (c: CancellationException) {
                                        throw c
                                    } catch (_: Exception) {
                                        withContext(Dispatchers.Main) {
                                            if (modelBestRealtimeSession === session) {
                                                val msg = "实时麦克风采集中断，请重连语音通话。"
                                                voiceReplyCaptionMutable.value = msg
                                                mutable.update { it.copy(assistantHint = msg) }
                                                realtimeVoiceStateMutable.value = VoiceState.Failed(turnId, VoiceState.Phase.RECOGNITION, null)
                                                session.close()
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        is ModelBestRealtimeEvent.Listening -> {
                            val t = ev.transcript?.trim().orEmpty()
                            if (t.isNotEmpty()) {
                                pendingUserTranscript = t
                                voiceUserCaptionMutable.value = t
                                realtimeVoiceStateMutable.value = VoiceState.Listening(turnId, t)
                                if (VoiceDismissMatcher.isDismiss(t)) {
                                    stopModelBestRealtimeCall()
                                    exitVoiceCall()
                                    return@collect
                                }
                            }
                        }
                        is ModelBestRealtimeEvent.SpokenDelta -> {
                            commitUserTranscript()
                            if (!ev.text.isNullOrEmpty()) {
                                replyBuffer.append(ev.text)
                                voiceReplyCaptionMutable.value = replyBuffer.toString().takeLast(320)
                            }
                            val pcm = ev.pcm24k
                            if (pcm != null && pcm.isNotEmpty()) {
                                if (!effectiveIsO5 && activePlayback != null && modelBestPlaybackSession == null) {
                                    // Explicit tap-to-interrupt invalidated this interval.
                                    suppressInterruptedAudio = true
                                }
                                if (!suppressInterruptedAudio) {
                                    val sink = ensurePlayback()
                                    playbackInProgress.set(true)
                                    realtimeVoiceStateMutable.value = VoiceState.Speaking(turnId, null)
                                    sink.enqueue(com.aqaraassistant.voice.AudioFrame(pcm))
                                    receivedPcmBytes += pcm.size.toLong()
                                }
                            }
                        }
                        is ModelBestRealtimeEvent.SpokenEnd -> {
                            commitUserTranscript()
                            val spoken = ev.fullText?.takeIf { it.isNotBlank() } ?: replyBuffer.toString().trim()
                            replyBuffer.clear()
                            if (spoken.isNotBlank()) {
                                voiceReplyCaptionMutable.value = spoken.take(450)
                                appendChat(V3ChatRole.Assistant, spoken)
                            }
                            pendingUserTranscript = null
                            committedUserTranscript = null
                            committedLightTurn = null
                            voiceUserCaptionMutable.value = null
                            if (!effectiveIsO5) {
                                android.util.Log.d("ModelBestO45", "interval_end pcm_ms=${receivedPcmBytes / 48L} interrupted=$suppressInterruptedAudio")
                            }
                            receivedPcmBytes = 0L
                            suppressInterruptedAudio = false
                            activePlayback?.let { sink ->
                                activePlayback = null
                                drainingPlayback?.abort()
                                drainingPlayback = sink
                                drainJob = launch {
                                    try {
                                        sink.drain()
                                    } catch (c: CancellationException) {
                                        // Explicit interruption aborts the sink; don't resume stale state.
                                        coroutineContext.ensureActive()
                                    } catch (_: Exception) {
                                        if (modelBestRealtimeSession === session && drainingPlayback === sink) {
                                            voiceReplyCaptionMutable.value = "语音播放中断，请继续说话或重连。"
                                        }
                                    } finally {
                                        if (drainingPlayback === sink) {
                                            drainingPlayback = null
                                            if (modelBestPlaybackSession === sink) modelBestPlaybackSession = null
                                            if (activePlayback == null) playbackInProgress.set(false)
                                            if (modelBestRealtimeSession === session && activePlayback == null &&
                                                realtimeVoiceStateMutable.value !is VoiceState.Failed
                                            ) {
                                                realtimeVoiceStateMutable.value = VoiceState.Listening(turnId)
                                            }
                                        }
                                    }
                                }
                            } ?: run {
                                if (drainingPlayback == null && realtimeVoiceStateMutable.value !is VoiceState.Failed) {
                                    playbackInProgress.set(false)
                                    realtimeVoiceStateMutable.value = VoiceState.Listening(turnId)
                                }
                            }
                        }
                        is ModelBestRealtimeEvent.ToolCallRequested -> {
                            if (ev.name !in realtimeAllowedTools) {
                                session.sendToolResult(ev.toolCallId, "本次语音通话未授权此工具，未执行。")
                                return@collect
                            }
                            commitUserTranscript()
                            val originalVoicePrompt = committedUserTranscript.orEmpty()
                            val lightTurn = committedLightTurn
                            realtimeVoiceStateMutable.value = VoiceState.AwaitingDeviceResult(turnId)
                            launch {
                                val argsObj = runCatching {
                                    Json.parseToJsonElement(ev.argumentsJson).jsonObject
                                }.getOrElse { buildJsonObject {} }
                                val proposal = LlmToolProposal(
                                    callId = ev.toolCallId,
                                    name = ev.name,
                                    arguments = argsObj,
                                )
                                val resultText = when (
                                    val outcome = executeChatToolWithVerification(
                                        proposal = proposal,
                                        originalPrompt = originalVoicePrompt,
                                        approvedConfirmationId = null,
                                        lightTurn = lightTurn,
                                    )
                                ) {
                                    is ToolExecutionOutcome.Success -> outcome.payload
                                    is ToolExecutionOutcome.SubmittedUnconfirmed -> outcome.payload
                                    is ToolExecutionOutcome.OutcomeUnknown -> outcome.reason
                                    is ToolExecutionOutcome.Failed -> outcome.reason
                                    is ToolExecutionOutcome.NeedsConfirmation -> {
                                        pendingToolConfirmationMutable.value = outcome.pending
                                        "该操作涉及安全确认，已在手机屏幕上弹出确认弹窗，请用户点击确认后再执行，切勿提前说已完成。"
                                    }
                                }
                                session.sendToolResult(ev.toolCallId, resultText)
                            }
                        }
                        is ModelBestRealtimeEvent.Warning -> {
                            mutable.update { it.copy(assistantHint = ev.message) }
                        }
                        is ModelBestRealtimeEvent.Error -> {
                            mutable.update { it.copy(assistantHint = ev.message) }
                            voiceReplyCaptionMutable.value = ev.message
                            realtimeVoiceStateMutable.value = VoiceState.Failed(turnId, VoiceState.Phase.RESOLUTION, null)
                        }
                        is ModelBestRealtimeEvent.Closed -> {
                            if (!effectiveIsO5) drainJob?.join()
                            if (voiceCallActiveMutable.value && realtimeVoiceStateMutable.value !is VoiceState.Failed) {
                                realtimeVoiceStateMutable.value = VoiceState.Idle
                            }
                        }
                    }
                }
            } catch (c: CancellationException) {
                throw c
            } catch (e: Exception) {
                val msg = e.message?.take(120) ?: "面壁实时语音连接失败，请检查 API Key 或网络"
                mutable.update { it.copy(assistantHint = msg) }
                voiceReplyCaptionMutable.value = msg
                realtimeVoiceStateMutable.value = VoiceState.Failed(turnId, VoiceState.Phase.RECOGNITION, null)
            } finally {
                micCollectJob?.cancel()
                val ownActive = activePlayback
                val ownDraining = drainingPlayback
                ownActive?.abort()
                ownDraining?.abort()
                if (modelBestPlaybackSession === ownActive || modelBestPlaybackSession === ownDraining) {
                    modelBestPlaybackSession = null
                }
                val own = ownedSession
                own?.close()
                if (modelBestRealtimeSession === own) modelBestRealtimeSession = null
            }
        }
    }

    private fun stopModelBestRealtimeCall() {
        if (modelBestRealtimeSession != null) clearLightFocus()
        modelBestPlaybackSession?.abort()
        modelBestPlaybackSession = null
        modelBestRealtimeSession?.close()
        modelBestRealtimeSession = null
        modelBestRealtimeJob?.cancel()
        modelBestRealtimeJob = null
        realtimeVoiceStateMutable.value = VoiceState.Idle
    }

    internal fun finishOrInterruptVoice() {
        silenceAutoSubmitJob?.cancel()
        silenceAutoSubmitJob = null
        if (state.value.voicePrefs.callProvider != VoiceCallProvider.PIPELINE) {
            modelBestPlaybackSession?.abort()
            modelBestPlaybackSession = null
            modelBestRealtimeSession?.interrupt()
            return
        }
        if (voiceState.value is VoiceState.Listening && !micFinished.value) {
            micFinished.value = true
            micStopInput?.invoke()
        } else {
            interruptVoice()
        }
    }

    internal fun interruptVoice() {
        silenceAutoSubmitJob?.cancel()
        silenceAutoSubmitJob = null
        ++voiceStartEpoch
        voicePrepare?.cancel()
        voicePrepare = null
        preparingVoice.value = false
        stopModelBestRealtimeCall()
        azVoice.interrupt()
        micStopInput = null
        standardVoiceOnDeviceStop = null
        micFinished.value = false
        mutable.update { it.copy(assistantText = null, assistantHint = null) }
    }

    private fun listenIdleTimeoutMs(): Long =
        state.value.voicePrefs.listenIdleTimeoutSeconds.coerceIn(1, 120) * 1000L

    private fun cancelListenIdleTimeout() {
        listenIdleJob?.cancel()
        listenIdleJob = null
    }

    private fun scheduleListenIdleTimeout(onTimeout: () -> Unit) {
        cancelListenIdleTimeout()
        val epoch = ++listenIdleEpoch
        listenIdleJob = viewModelScope.launch {
            delay(listenIdleTimeoutMs())
            if (epoch == listenIdleEpoch) onTimeout()
        }
    }

    private fun resetListenIdleTimeout(onTimeout: () -> Unit) {
        scheduleListenIdleTimeout(onTimeout)
    }

    private suspend fun handleVoiceDismiss(heard: String, endAfterAck: Boolean): Boolean {
        if (!VoiceDismissMatcher.isDismiss(heard)) return false
        cancelListenIdleTimeout()
        if (endAfterAck) voiceEndAfterDismiss = true
        speakBlocking("好的")
        return true
    }

    /** Immediately aborts ALL active TTS playback so the microphone never records speaker output. */
    private fun stopAllPlaybackNow() {
        autoSpeakJob?.cancel()
        autoSpeakJob = null
        voiceTestJob?.cancel()
        voiceTestJob = null
        if (voiceState.value.isVoiceRunning()) {
            interruptVoice()
        }
    }

    private suspend fun speakBlocking(text: String) {
        val clean = text.trim().take(420)
        if (clean.isEmpty() || !isCurrentTtsUsable()) return
        var session: com.aqaraassistant.voice.PlaybackOutput.Session? = null
        try {
            session = azPlayback.open()
            dynamicTts.synthesize(clean).collect { frame -> session.enqueue(frame) }
            session.drain()
        } catch (c: CancellationException) {
            session?.abort()
            throw c
        } catch (_: Exception) {
            runCatching { session?.drain() }
            session?.abort()
        }
    }

    // --- Home Page In-Place Gemini Voice Bar (never leaves Home page!) ---
    internal fun stopHomeVoiceBar() {
        cancelListenIdleTimeout()
        homeSilenceJob?.cancel()
        homeSilenceJob = null
        homeStopInput?.invoke()
        homeStopInput = null
        homeVoiceJob?.cancel()
        homeVoiceJob = null
        stopAllPlaybackNow()
        homeBarActiveMutable.value = false
        homeBarStatusMutable.value = null
        homeBarTranscriptMutable.value = null
    }

    internal fun stopAssistFloatingVoice() {
        assistSilenceJob?.cancel()
        assistSilenceJob = null
        assistIdleExitJob?.cancel()
        assistIdleExitJob = null
        assistStopInput?.invoke()
        assistStopInput = null
        assistVoiceJob?.cancel()
        assistVoiceJob = null
        assistPostSpeakIdleGate.disarm()
        stopAllPlaybackNow()
        assistPhaseMutable.value = AssistVoicePhase.Idle
        assistCaptionMutable.value = null
        assistReplyMutable.value = null
        assistShouldCloseMutable.value = false
    }

    internal fun startAssistFloatingVoice(greeting: String) {
        if (assistVoiceJob?.isActive == true) {
            stopAssistFloatingVoice()
        }
        stopHomeVoiceBar()
        interruptVoice()
        assistVoiceJob = viewModelScope.launch {
            assistOverlayActiveMutable.value = true
            try {
                awaitSessionHydration()
                val readiness = AppSessionReadiness.evaluateVoiceAssist(readinessInput())
                if (!readiness.ready) {
                    val app = getApplication<Application>()
                    assistCaptionMutable.value = readiness.userMessage(app).ifBlank {
                        app.getString(R.string.assist_configure_hint)
                    }
                    assistPhaseMutable.value = AssistVoicePhase.Idle
                    return@launch
                }
                var playGreeting = true
                while (coroutineContext.isActive && assistOverlayForeground) {
                    if (playGreeting) {
                        assistPhaseMutable.value = AssistVoicePhase.Speaking
                        speakBlocking(greeting)
                        delay(220L)
                        playGreeting = false
                    }
                    val heard = runAssistListeningPass()
                    if (heard == null) {
                        assistShouldCloseMutable.value = true
                        break
                    }
                    if (handleVoiceDismiss(heard, endAfterAck = false)) break
                    assistPhaseMutable.value = AssistVoicePhase.Processing
                    assistReplyMutable.value = null
                    appendChat(V3ChatRole.User, heard)
                    val reply = executeLlmWithHomeTools(heard, forVoice = true)
                        .trim().ifBlank { "没有收到明确结果，请检查设备状态。" }
                    appendChat(V3ChatRole.Assistant, reply)
                    assistReplyMutable.value = reply.take(200)
                    assistPhaseMutable.value = AssistVoicePhase.Speaking
                    speakBlocking(reply)
                    assistPostSpeakIdleGate.armForNextListen()
                }
            } catch (c: CancellationException) {
                throw c
            } catch (e: Exception) {
                assistCaptionMutable.value = e.message?.take(120) ?: "语音处理未完成，请再试一次"
                assistPhaseMutable.value = AssistVoicePhase.Idle
            } finally {
                assistOverlayActiveMutable.value = false
                assistPhaseMutable.value = AssistVoicePhase.Idle
            }
        }
    }

    /** @return final transcript or null when idle timeout requests overlay exit. */
    private suspend fun runAssistListeningPass(): String? {
        assistPhaseMutable.value = AssistVoicePhase.Listening
        assistCaptionMutable.value = null
        var latestInterim = ""
        var finalText = ""
        val idleStart = System.currentTimeMillis()
        assistIdleExitJob?.cancel()
        assistIdleExitJob = viewModelScope.launch {
            while (coroutineContext.isActive) {
                delay(200L)
                if (assistPostSpeakIdleGate.shouldExitAfterMs(System.currentTimeMillis() - idleStart)) {
                    assistStopInput?.invoke()
                    return@launch
                }
            }
        }
        val attempt = openAsrAttempt { assistStopInput = it }
        try {
            attempt.flow.collect { item ->
                when (item) {
                    is Transcript.Interim -> {
                        latestInterim = item.text
                        assistCaptionMutable.value = item.text
                        if (VoiceDismissMatcher.isDismiss(item.text)) {
                            assistStopInput?.invoke()
                        } else if (VoiceSpeechActivity.isValidAsrSpeech(item.text)) {
                            assistPostSpeakIdleGate.onValidSpeech()
                            assistSilenceJob?.cancel()
                            assistSilenceJob = viewModelScope.launch {
                                delay(AssistVoiceLoopPolicy.TAIL_SILENCE_MS)
                                assistStopInput?.invoke()
                            }
                        }
                    }
                    is Transcript.Final -> {
                        finalText = item.text
                        assistCaptionMutable.value = item.text
                    }
                }
            }
        } finally {
            assistSilenceJob?.cancel()
            assistSilenceJob = null
            assistIdleExitJob?.cancel()
            assistIdleExitJob = null
            assistStopInput = null
            assistPostSpeakIdleGate.disarm()
        }
        val heard = finalText.trim().ifBlank { latestInterim.trim() }
        logAsrAttempt(attempt, heard, null)
        if (heard.isBlank()) return null
        return heard
    }

    internal fun tapHomeGeminiBar(greeting: String = "怎么啦，需要我做什么？") {
        if (!foreground || assistOverlayForeground) return
        if (homeBarActiveMutable.value) {
            stopHomeVoiceBar()
            return
        }
        homeVoiceJob?.cancel()
        homeVoiceJob = viewModelScope.launch {
            awaitSessionHydration()
            val readiness = AppSessionReadiness.evaluateVoiceAssist(readinessInput())
            if (!readiness.ready) {
                val app = getApplication<Application>()
                homeBarStatusMutable.value = readiness.userMessage(app).ifBlank {
                    app.getString(R.string.assist_configure_hint)
                }
                return@launch
            }
            startHomeGeminiBarSession(greeting)
        }
    }

    private suspend fun startHomeGeminiBarSession(greeting: String) {
        stopAllPlaybackNow()
        cancelHoldToTalk()
        homeBarActiveMutable.value = true
        homeBarTranscriptMutable.value = null
        homeBarStatusMutable.value = greeting
        try {
                // 1) Speak greeting first so mic opens ONLY after speaker finishes
                speakBlocking(greeting)
                delay(220L)
                coroutineContext.ensureActive()
                // 2) Open mic and listen with auto-endpointing (1.4s silence after speech)
                homeBarStatusMutable.value = "🎙 正在听你说…"
                var latestInterim = ""
                var finalText = ""
                scheduleListenIdleTimeout {
                    homeStopInput?.invoke()
                }
                val attempt = openAsrAttempt { homeStopInput = it }
                try {
                    attempt.flow.collect { item ->
                        when (item) {
                            is Transcript.Interim -> {
                                latestInterim = item.text
                                homeBarTranscriptMutable.value = "🎙 ${item.text}"
                                if (VoiceDismissMatcher.isDismiss(item.text)) {
                                    homeStopInput?.invoke()
                                } else if (VoiceSpeechActivity.isValidAsrSpeech(item.text)) {
                                    resetListenIdleTimeout { homeStopInput?.invoke() }
                                    homeSilenceJob?.cancel()
                                    homeSilenceJob = viewModelScope.launch {
                                        delay(1400L)
                                        homeStopInput?.invoke()
                                    }
                                }
                            }
                            is Transcript.Final -> {
                                finalText = item.text
                                homeBarTranscriptMutable.value = "🎙 ${item.text}"
                            }
                        }
                    }
                } finally {
                    cancelListenIdleTimeout()
                    homeSilenceJob?.cancel()
                    homeSilenceJob = null
                    homeStopInput = null
                }
                val heard = finalText.trim().ifBlank { latestInterim.trim() }
                logAsrAttempt(attempt, heard, null)
                if (heard.isBlank()) {
                    val capture = captureOf(attempt)
                    if (attempt.plan.reroutedFrom != null || capture.heardSpeech()) {
                        homeBarStatusMutable.value = emptyAsrHint(attempt, null)
                        homeBarClearHintJob?.cancel()
                        homeBarClearHintJob = viewModelScope.launch {
                            delay(3_500L)
                            if (!homeBarActiveMutable.value) homeBarStatusMutable.value = null
                        }
                    } else {
                        homeBarStatusMutable.value = null
                    }
                    homeBarTranscriptMutable.value = null
                    return
                }
                if (handleVoiceDismiss(heard, endAfterAck = false)) return
                // 3) Process via AI + MCP right on Home, then speak reply
                cancelListenIdleTimeout()
                homeBarStatusMutable.value = "✦ 正在处理…"
                appendChat(V3ChatRole.User, heard)
                val reply = executeLlmWithHomeTools(heard, forVoice = true)
                    .trim().ifBlank { "没有收到明确结果，请检查设备状态。" }
                appendChat(V3ChatRole.Assistant, reply)
                homeBarTranscriptMutable.value = reply.take(60)
                homeBarStatusMutable.value = "🔊 正在回复…"
                speakBlocking(reply)
                homeBarStatusMutable.value = null
        } catch (c: CancellationException) {
            throw c
        } catch (e: Exception) {
            homeBarStatusMutable.value = e.message?.take(100) ?: "语音处理未完成，请再试一次"
            homeBarClearHintJob?.cancel()
            homeBarClearHintJob = viewModelScope.launch {
                delay(3_500L)
                if (!homeBarActiveMutable.value) homeBarStatusMutable.value = null
            }
        } finally {
            homeBarActiveMutable.value = false
            homeStopInput = null
        }
    }

    internal fun startHomeHoldToTalk() {
        if (!foreground || !hasMicrophonePermission()) return
        val plan = currentHoldPlan()
        if (!holdEngineReady(plan.engine) ||
            !state.value.isWorkModelReady(localModelsState.value.activeLoadedModelId != null)
        ) {
            homeBarStatusMutable.value = when {
                !state.value.isWorkModelReady(localModelsState.value.activeLoadedModelId != null) ->
                    "请先在「我的」配置工作模型与语音识别"
                else -> plan.statusLine ?: "请先在「我的」配置语音识别"
            }
            homeBarClearHintJob?.cancel()
            homeBarClearHintJob = viewModelScope.launch {
                delay(3_500L)
                if (!homeBarActiveMutable.value) homeBarStatusMutable.value = null
            }
            return
        }
        stopHomeVoiceBar()
        cancelHoldToTalk()
        homeBarClearHintJob?.cancel()
        homePostReleaseWatchdog?.cancel()
        homeReleaseRequested.set(false)
        homeBarActiveMutable.value = true
        homeBarTranscriptMutable.value = null
        homeBarStatusMutable.value = plan.statusLine?.let { "🎙 $it" } ?: "🎙 正在听… 松手自动转写"
        homeVoiceJob = viewModelScope.launch {
            var latestInterim = ""
            var finalText = ""
            var errorText: String? = null
            var attempt: AsrAttempt? = null
            try {
                // Wait 180ms after aborting playback so speaker audio never leaks into mic
                delay(180L)
                ensureActive()
                if (homeReleaseRequested.get()) {
                    errorText = "按住时间太短，请按住说话"
                    return@launch
                }
                val opened = openAsrAttempt(plan) { stop ->
                    homeStopInput = stop
                    if (homeReleaseRequested.get()) {
                        stop()
                    }
                }
                attempt = opened
                opened.flow.collect { item ->
                    when (item) {
                        is Transcript.Interim -> {
                            latestInterim = item.text
                            homeBarTranscriptMutable.value = if (homeReleaseRequested.get()) {
                                "⏳ 正在转写：${item.text}"
                            } else {
                                "🎙 ${item.text}（松手发送）"
                            }
                        }
                        is Transcript.Final -> {
                            finalText = item.text
                            homeBarTranscriptMutable.value = "🎙 ${item.text}"
                        }
                    }
                }
            } catch (c: CancellationException) {
                if (homeReleaseRequested.get() && homeBarStatusMutable.value?.startsWith("⏳") == true) {
                    errorText = "语音转写超时，请重试或切换识别引擎"
                }
                throw c
            } catch (e: Exception) {
                errorText = e.message?.trim()?.takeIf { it.isNotEmpty() }?.take(100)
                    ?: "识别未完成，请重试"
            } finally {
                homePostReleaseWatchdog?.cancel()
                homePostReleaseWatchdog = null
                cancelListenIdleTimeout()
                homeStopInput = null
                val recognized = finalText.trim().ifBlank { latestInterim.trim() }
                logAsrAttempt(attempt, recognized, errorText)
                if (recognized.isNotBlank() && foreground) {
                    if (VoiceDismissMatcher.isDismiss(recognized)) {
                        try {
                            speakBlocking("好的")
                        } catch (_: CancellationException) {
                        }
                        homeBarStatusMutable.value = null
                        homeBarTranscriptMutable.value = null
                        homeBarActiveMutable.value = false
                    } else {
                        homeBarStatusMutable.value = "✦ 正在执行…"
                        homeBarTranscriptMutable.value = recognized
                        appendChat(V3ChatRole.User, recognized)
                        val reply = try {
                            executeLlmWithHomeTools(recognized, forVoice = true).trim().ifBlank { "没有收到明确结果，请检查设备状态。" }
                        } catch (c: CancellationException) {
                            throw c
                        } catch (_: Exception) {
                            "处理失败，请重试。"
                        }
                        appendChat(V3ChatRole.Assistant, reply)
                        homeBarTranscriptMutable.value = reply.take(60)
                        homeBarStatusMutable.value = "🔊 正在回复…"
                        speakBlocking(reply)
                        homeBarStatusMutable.value = null
                        homeBarActiveMutable.value = false
                    }
                } else {
                    homeBarTranscriptMutable.value = null
                    homeBarActiveMutable.value = false
                    val hint = emptyAsrHint(attempt, errorText)
                    homeBarStatusMutable.value = hint
                    homeBarClearHintJob?.cancel()
                    homeBarClearHintJob = viewModelScope.launch {
                        delay(3_500L)
                        if (!homeBarActiveMutable.value) homeBarStatusMutable.value = null
                    }
                }
            }
        }
    }

    internal fun releaseHomeHoldToTalk() {
        homeReleaseRequested.set(true)
        if (homeBarActiveMutable.value && homeBarStatusMutable.value?.startsWith("🎙") == true) {
            homeBarStatusMutable.value = "⏳ 正在识别转写…"
        }
        homeStopInput?.invoke()
        if (homeVoiceJob?.isActive == true && homePostReleaseWatchdog?.isActive != true) {
            homePostReleaseWatchdog = viewModelScope.launch {
                delay(15_000L)
                if (homeVoiceJob?.isActive == true && homeReleaseRequested.get()) {
                    homeVoiceJob?.cancel()
                    homeBarActiveMutable.value = false
                    homeBarTranscriptMutable.value = null
                    homeBarStatusMutable.value = "语音转写超时，请重试或切换识别引擎"
                    homeBarClearHintJob?.cancel()
                    homeBarClearHintJob = viewModelScope.launch {
                        delay(3_500L)
                        if (!homeBarActiveMutable.value) homeBarStatusMutable.value = null
                    }
                }
            }
        }
    }

    // --- Integrated Hold-to-Talk in AI Chat input box (interrupts playback anytime, zero echo bleed) ---
    internal fun startHoldToTalk() {
        if (!foreground || !hasMicrophonePermission()) return
        val plan = currentHoldPlan()
        if (!holdEngineReady(plan.engine)) {
            val hint = plan.statusLine ?: when (state.value.voicePrefs.sttProvider) {
                VoiceSttProvider.MODELBEST -> "面壁实时通话不提供可靠转写，请在设置中手动选择豆包或手机系统识别。"
                VoiceSttProvider.DOUBAO -> "请先在「我的 → 模型配置」配置豆包 STT，或切换为面壁/系统语音识别。"
                VoiceSttProvider.ON_DEVICE -> "请先授权麦克风权限后重试系统语音识别。"
            }
            mutable.update { it.copy(assistantHint = hint) }
            return
        }
        // Interrupt any ongoing TTS playback or in-flight AI turn immediately!
        stopAllPlaybackNow()
        assistantTurn?.cancel()
        assistantTurn = null
        holdPostReleaseWatchdog?.cancel()
        holdJob?.cancel()
        holdStopInput?.invoke()
        holdReleaseRequested.set(false)
        holdActiveMutable.value = true
        holdTranscriptMutable.value = null
        mutable.update { it.copy(assistantMode = V3AssistantMode.Idle, assistantHint = plan.statusLine) }
        holdJob = viewModelScope.launch {
            var latestInterim = ""
            var finalText = ""
            var errorMsg: String? = null
            var attempt: AsrAttempt? = null
            try {
                // Wait 180ms after stopping AudioTrack so playback audio is never captured by the mic
                delay(180L)
                ensureActive()
                if (holdReleaseRequested.get()) {
                    errorMsg = "按住时间太短，请按住说话"
                    return@launch
                }
                val opened = openAsrAttempt(plan) { stop ->
                    holdStopInput = stop
                    if (holdReleaseRequested.get()) {
                        stop()
                    }
                }
                attempt = opened
                opened.flow.collect { item ->
                    when (item) {
                        is Transcript.Interim -> {
                            latestInterim = item.text
                            holdTranscriptMutable.value = item.text
                        }
                        is Transcript.Final -> {
                            finalText = item.text
                            holdTranscriptMutable.value = item.text
                        }
                    }
                }
            } catch (c: CancellationException) {
                throw c
            } catch (e: Exception) {
                errorMsg = e.message?.trim()?.takeIf { it.isNotEmpty() }?.take(120)
                    ?: "语音识别失败，请检查 STT 配置或切换其它识别引擎。"
            } finally {
                holdPostReleaseWatchdog?.cancel()
                holdPostReleaseWatchdog = null
                cancelListenIdleTimeout()
                holdActiveMutable.value = false
                holdStopInput = null
                val recognized = finalText.trim().ifBlank { latestInterim.trim() }
                logAsrAttempt(attempt, recognized, errorMsg)
                holdTranscriptMutable.value = null
                if (recognized.isNotBlank() && foreground) {
                    if (VoiceDismissMatcher.isDismiss(recognized)) {
                        try {
                            speakBlocking("好的")
                        } catch (_: CancellationException) {
                        }
                    } else {
                        sendText(recognized)
                    }
                } else if (foreground) {
                    mutable.update { it.copy(assistantHint = emptyAsrHint(attempt, errorMsg)) }
                }
            }
        }
    }

    internal fun releaseHoldToTalk() {
        holdReleaseRequested.set(true)
        if (holdActiveMutable.value && holdTranscriptMutable.value.isNullOrBlank()) {
            holdTranscriptMutable.value = "⏳ 正在识别转写…"
        }
        holdStopInput?.invoke()
        if (holdJob?.isActive == true && holdPostReleaseWatchdog?.isActive != true) {
            holdPostReleaseWatchdog = viewModelScope.launch {
                delay(15_000L)
                if (holdJob?.isActive == true && holdReleaseRequested.get()) {
                    holdJob?.cancel()
                    holdActiveMutable.value = false
                    holdTranscriptMutable.value = null
                    mutable.update { it.copy(assistantHint = "语音转写超时，请重试或切换其它识别引擎") }
                }
            }
        }
    }

    private fun cancelHoldToTalk() {
        holdPostReleaseWatchdog?.cancel()
        holdPostReleaseWatchdog = null
        holdReleaseRequested.set(false)
        cancelListenIdleTimeout()
        holdStopInput?.invoke()
        holdStopInput = null
        holdJob?.cancel()
        holdJob = null
        holdActiveMutable.value = false
        holdTranscriptMutable.value = null
    }

    override fun onCleared() {
        localPreparation?.cancel()
        kotlinx.coroutines.runBlocking {
            aqaraMcpChatRuntime.shutdown()
            localModelManager.unloadModel()
        }
        (getApplication<Application>() as? AqaraApplication)?.lowMemoryTrimHandler = null
        stopHomeVoiceBar()
        stopModelBestRealtimeCall()
        azVoice.interrupt()
        azPlayback.close()
        super.onCleared()
    }

    // --- Bidirectional Voice Call Turn Resolution via LLM + Aqara MCP ---
    private suspend fun resolveVoiceTurn(heard: String): VoiceResolution {
        coroutineContext.ensureActive()
        if (VoiceDismissMatcher.isDismiss(heard)) {
            voiceEndAfterDismiss = true
            voiceUserCaptionMutable.value = heard
            return VoiceResolution.Reply("好的")
        }
        voiceUserCaptionMutable.value = heard
        appendChat(V3ChatRole.User, heard)
        val reply = executeLlmWithHomeTools(heard, forVoice = true)
            .trim()
            .ifBlank { "没有收到明确结果，请检查设备状态。" }
            .take(450)
        voiceReplyCaptionMutable.value = reply
        appendChat(V3ChatRole.Assistant, reply)
        return VoiceResolution.Reply(reply)
    }

    private fun appendChat(role: V3ChatRole, text: String, streaming: Boolean = false): Long {
        val id = chatIdGen.getAndIncrement()
        chatMutable.update { old -> (old + V3ChatMessage(id, role, text, streaming)).takeLast(60) }
        return id
    }

    private fun updateChat(id: Long, text: String, streaming: Boolean) {
        chatMutable.update { list ->
            list.map { if (it.id == id) it.copy(text = text, streaming = streaming) else it }
        }
    }

    private fun removeBlankBubble(id: Long) {
        if (id <= 0L) return
        chatMutable.update { list -> list.filterNot { it.id == id && it.text.isBlank() } }
    }

    fun clearChat() {
        clearLightFocus()
        assistantTurn?.cancel()
        assistantTurn = null
        chatMutable.value = emptyList()
        mutable.update { it.copy(assistantMode = V3AssistantMode.Idle, assistantText = null, assistantHint = null) }
    }

    private fun defaultCardName(endpointName: String, deviceName: String): String {
        val ep = endpointName.trim()
        return if (ep.isNotEmpty() && !ep.startsWith("lumi.", ignoreCase = true)) ep else deviceName.trim()
    }

    private fun promptDevices(prompt: String, names: Map<String, String>, limit: Int): List<DeviceBinding> {
        val hidden = prefs.hiddenIds()
        val visible = deviceBindings.values.filter { it.stableId !in hidden }
        val ranked = visible.map { b ->
            val name = names[b.stableId] ?: defaultCardName(b.endpointName, b.deviceName)
            val roomHit = b.roomName.isNotBlank() && prompt.contains(b.roomName, true)
            val nameHit = name.isNotBlank() && prompt.contains(name, true)
            b to ((if (roomHit) 2 else 0) + (if (nameHit) 1 else 0))
        }.sortedByDescending { it.second }
        val relevant = ranked.filter { it.second > 0 }
        val broad = listOf("全屋", "家里", "所有", "全部", "哪些", "除了").any { prompt.contains(it) }
        return if (!broad && relevant.isNotEmpty()) relevant.take(8).map { it.first }
        else ranked.take(limit).map { it.first }
    }

    private fun buildCompactLocalHomeContextPrompt(prompt: String = ""): String {
        val customNames = prefs.customNames()
        val devicesCompact = promptDevices(prompt, customNames, 24)
            .joinToString(";") { binding ->
                val display = customNames[binding.stableId] ?: defaultCardName(binding.endpointName, binding.deviceName)
                "${binding.roomName}:$display"
            }
        val scenes = (syncedScenes.map { it.name } + aiScenesMutable.value.map { it.name }).distinct().sortedByDescending { prompt.contains(it) }.take(12)
        return buildString {
            append(LocalChatPolicy.SYSTEM)
            append("\n单盏灯的开关/调亮度/调色温请调用 control_light（可同时传 action 和 brightness）；查询全屋灯具与设备状态请调用 list_home_devices。")
            append("\n批量开关灯只调用 set_devices_power，指定房间全部灯打开并调光只调用 turn_on_room_lights_at_brightness。一次调用，不拆分、不扩大范围，核实前不报成功。")
            if (devicesCompact.isNotBlank()) append("\n候选设备（非完整目录，重名先追问，状态必须实时查询）:$devicesCompact")
            if (scenes.isNotEmpty()) append("\n场景:${scenes.joinToString(",")}")
        }
    }

    private var localPreparation: Job? = null

    fun prepareLocal(force: Boolean = false) {
        localPreparation?.cancel()
        localPreparation = viewModelScope.launch {
            val power = getApplication<Application>().getSystemService(android.os.PowerManager::class.java)
            fun idle() = foreground && assistantTurn?.isActive != true && !voiceState.value.isVoiceRunning() &&
                power != null && !power.isPowerSaveMode &&
                power.currentThermalStatus < android.os.PowerManager.THERMAL_STATUS_MODERATE
            if (!force) delay(250L)
            if (!idle()) {
                if (force) localModelManager.reportStatusNotice("请在手机空闲、温度正常且关闭省电模式时重试。")
                return@launch
            }
            localModelManager.warmupSystemPrompt(LocalChatPolicy.SYSTEM)
            if (!force) delay(3000L)
            if (idle()) localModelManager.tuneCpu(force) { idle() }
        }
    }

    private suspend fun loadLocalModelSafely(
        modelId: String,
    ): Result<com.aqaraassistant.localllm.LocalModelSpec> {
        localPreparation?.cancel()
        val useGpu = prefs.localModelUseGpu()
        localModelManager.selectPartialGpu(useGpu && prefs.localPartialGpu())
        prefs.markLocalModelLoadPending(modelId, useGpu)
        return try {
            localModelManager.loadModel(modelId, useGpu = useGpu).onSuccess { prepareLocal() }
        } finally {
            prefs.clearLocalModelLoadPending()
        }
    }

    private fun restoreLocalModel(): Job? {
        if (state.value.modelRunMode == ModelRunMode.CLOUD) return null
        return localOperations.restore(::canAutoReloadSavedLocalModel) { loadLocalModelSafely(it) }
    }

    private fun canAutoReloadSavedLocalModel(): String? {
        val mode = state.value.modelRunMode
        if (mode != ModelRunMode.ON_DEVICE && mode != ModelRunMode.HYBRID) return null
        if (localModelsState.value.activeLoadedModelId != null) return null
        val savedId = prefs.activeLocalModelId()?.takeIf { it.isNotBlank() } ?: return null
        if (savedId == com.aqaraassistant.localllm.MiniCpmModelCatalog.MINICPM5_1B_ID) {
            prefs.setActiveLocalModelId(null)
            return null
        }
        val downloaded = localModelsState.value.entries.any {
            it.spec.id == savedId && (it.state == LocalModelInstallState.DOWNLOADED || it.state == LocalModelInstallState.LOADED)
        }
        return if (downloaded) savedId else null
    }

    private fun buildHomeContextPrompt(prompt: String): String {
        val customNames = prefs.customNames()
        val devicesSummary = promptDevices(prompt, customNames, 48)
            .joinToString("；") { binding ->
                val display = customNames[binding.stableId] ?: defaultCardName(binding.endpointName, binding.deviceName)
                val st = deviceStatusesByKey[binding.key]?.summary ?: "未知"
                val role = if (binding.isLight) "灯具(支持开关/亮度/色温/颜色)" else if (binding.switchable) "开关(支持开关)" else binding.kind.label
                "${binding.roomName}的「$display」[$role，当前：$st]"
            }
        val mcpScenes = syncedScenes.joinToString("、") { "「${it.name}」" }
        val customScenes = aiScenesMutable.value.joinToString("、") { "「${it.name}」" }
        val automations = aiAutomationsMutable.value.joinToString("、") { "「${it.name}@${it.timeHHmm}」" }
        val memorySummary = memoryGraph.promptSummary()
        return buildString {
            append(LlmCurrentTime.systemPromptSnippet())
            append(" ")
            append("你是用户的私人智能家居语音与对话助手，可以自由聊天交流，也可以控制 Aqara 设备、一句话创建场景与定时自动化，并持续记住用户的偏好知识图谱。")
            if (devicesSummary.isNotBlank()) append("候选设备（目录可能不完整，状态为缓存，需实时查询）：$devicesSummary。")
            if (mcpScenes.isNotBlank()) append("Aqara 家庭场景：$mcpScenes。")
            if (customScenes.isNotBlank()) append("AI 自定义场景：$customScenes。")
            if (automations.isNotBlank()) append("AI 定时自动化：$automations。")
            if (memorySummary.isNotBlank()) append("用户个人偏好知识图谱：$memorySummary。")
            append("支持口语化模糊理解：用户无需说出完整的设备或场景全称（例如说“客厅灯”、“床下那个灯带”、“H1”、“把灯调暖一点/暗一点/亮一点”），只在唯一匹配且房间一致时执行，目标不明确先追问，禁止猜测；若说“暖一点→3000K，冷一点→5500K，暗一点→30%，亮一点→90%”。当用户说“设置XX模式/场景”时请调用 create_ai_scene；当用户说定时/闹钟/延迟任务时请调用 create_automation；当用户提到生活习惯或灯光偏好时请调用 save_memory_fact 记住。")
            append("地理围栏、蓝牙/WiFi 到场、传感器与时间等手机端自动化请在本 App 内通过 propose_local_automation 或「记忆偏好/场景/自动化」手动创建与试跑，不要引导用户去 Aqara App 配置地理围栏。需要精确时间请调用 get_current_time；需要日程请调用 read_calendar_events（需日历权限）；需要当前城市或区域时请调用 get_current_location。")
            append(LlmDeviceControlPolicy.SYSTEM_TOOL_DISCIPLINE)
        }
    }

    private fun smartHomeToolDefinitions(): List<LlmToolDefinition> {
        val commonTools = listOf(
            LlmToolDefinition(
                name = "get_current_location",
                description = "获取手机当前大致位置（城市/区县文字）。无定位权限时提示用户在本 App「我的」→「权限」开启定位。",
                inputSchema = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {}
                },
            ),
            LlmCurrentTime.toolDefinition(),
            CalendarLlmTools.readEventsDefinition(),
            CalendarLlmTools.listCalendarsDefinition(),
            LlmToolDefinition(
                name = "create_ai_scene",
                description = "一句话创建并保存 AI 自定义智能场景（如会客模式：客厅所有灯光色温4500K、亮度80），后续可在场景页一键执行或语音触发",
                inputSchema = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("name") { put("type", "string"); put("description", "场景名称，例如：会客模式") }
                        putJsonObject("description") { put("type", "string"); put("description", "场景简短描述") }
                        putJsonObject("actions") {
                            put("type", "array")
                            put("description", "场景包含的设备动作列表")
                            putJsonObject("items") {
                                put("type", "object")
                                putJsonObject("properties") {
                                    putJsonObject("device_query") { put("type", "string"); put("description", "设备名或“所有灯光”") }
                                    putJsonObject("room_name") { put("type", "string"); put("description", "房间名称，如客厅、主卧，可选") }
                                    putJsonObject("action") { put("type", "string"); put("description", "on 或 off，可选") }
                                    putJsonObject("brightness") { put("type", "integer"); put("description", "亮度 1-100，可选") }
                                    putJsonObject("color_temperature") { put("type", "integer"); put("description", "色温 2700-6500，可选") }
                                    putJsonObject("color") { put("type", "string"); put("description", "颜色名称或 #RRGGBB，可选") }
                                    putJsonObject("delay_minutes") { put("type", "integer"); put("description", "延迟执行分钟数，默认 0") }
                                }
                                put("required", buildJsonArray { add(JsonPrimitive("device_query")) })
                            }
                        }
                    }
                    put("required", buildJsonArray { add(JsonPrimitive("name")); add(JsonPrimitive("actions")) })
                },
            ),
            LlmToolDefinition(
                name = "propose_local_automation",
                description = "根据自然语言生成手机端自动化规则草案（蓝牙/WiFi/地理围栏/传感器/时间等），仅预览，须经用户确认后才保存",
                inputSchema = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("description") {
                            put("type", "string")
                            put("description", "用户描述的自动化，例如：连上车载蓝牙就打开车库灯；客厅温度超过28度开空调")
                        }
                    }
                    put("required", buildJsonArray { add(JsonPrimitive("description")) })
                },
            ),
            LlmToolDefinition(
                name = "create_automation",
                description = "一句话创建定时自动化或起床闹钟（支持延迟关闭，如早上8点叫我起床，主卧床下灯带亮度25%，10分钟后关闭）",
                inputSchema = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("name") { put("type", "string"); put("description", "自动化名称，例如：早安起床") }
                        putJsonObject("time") { put("type", "string"); put("description", "24小时制触发时间 HH:mm，例如 08:00") }
                        putJsonObject("repeat_daily") { put("type", "boolean"); put("description", "是否每天重复，默认 true") }
                        putJsonObject("wake_up_message") { put("type", "string"); put("description", "到点时的语音提醒/叫醒内容，可选") }
                        putJsonObject("actions") {
                            put("type", "array")
                            put("description", "到点后执行的设备动作列表，可带 delay_minutes 实现如10分钟后关闭")
                            putJsonObject("items") {
                                put("type", "object")
                                putJsonObject("properties") {
                                    putJsonObject("device_query") { put("type", "string"); put("description", "设备名或“所有灯光”") }
                                    putJsonObject("room_name") { put("type", "string"); put("description", "房间名称，可选") }
                                    putJsonObject("action") { put("type", "string"); put("description", "on 或 off，可选") }
                                    putJsonObject("brightness") { put("type", "integer"); put("description", "亮度 1-100，可选") }
                                    putJsonObject("color_temperature") { put("type", "integer"); put("description", "色温 2700-6500，可选") }
                                    putJsonObject("color") { put("type", "string"); put("description", "颜色，可选") }
                                    putJsonObject("delay_minutes") { put("type", "integer"); put("description", "延迟分钟数，如10分钟后关闭填10，默认0") }
                                }
                                put("required", buildJsonArray { add(JsonPrimitive("device_query")) })
                            }
                        }
                    }
                    put("required", buildJsonArray { add(JsonPrimitive("name")); add(JsonPrimitive("time")); add(JsonPrimitive("actions")) })
                },
            ),
            LlmToolDefinition(
                name = "save_memory_fact",
                description = "保存用户偏好、生活习惯、作息或房间偏好的三元组到本地记忆知识图谱",
                inputSchema = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("subject") { put("type", "string"); put("description", "主体，如：用户、客厅、主卧") }
                        putJsonObject("relation") { put("type", "string"); put("description", "关系，如：偏好色温、起床时间、喜欢") }
                        putJsonObject("target") { put("type", "string"); put("description", "目标值，如：3000K暖光、08:00") }
                        putJsonObject("category") { put("type", "string"); put("description", "分类：偏好/作息/灯光/房间") }
                        putJsonObject("detail") { put("type", "string"); put("description", "补充说明，可选") }
                    }
                    put("required", buildJsonArray { add(JsonPrimitive("subject")); add(JsonPrimitive("relation")); add(JsonPrimitive("target")) })
                },
            ),
            LlmToolDefinition(
                name = "query_memory_graph",
                description = "检索用户偏好知识图谱中的记忆",
                inputSchema = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("keyword") { put("type", "string"); put("description", "关键词，可留空返回全部") }
                    }
                },
            ),
            LocalOperationLogTool.definition(),
        )
        if (!com.aqaraassistant.app.readiness.AppSessionReadiness.credentialUsable(state.value.aqara)) {
            return commonTools
        }
        return listOf(
            LlmToolDefinition(
                name = "control_light",
                description = "按中文设备名控制灯具或开关；关灯(action=off)时严禁传brightness/color_temperature/color，仅在用户明确要求调亮度或色温时才传可选调节参数",
                inputSchema = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("device_name") { put("type", "string"); put("description", "设备或灯具卡片名称，例如：客厅灯带、客厅主灯、墙壁开关H1") }
                        putJsonObject("action") {
                            put("type", "string")
                            put("enum", buildJsonArray { add(JsonPrimitive("on")); add(JsonPrimitive("off")) })
                            put("description", "开关动作：on 或 off，可选")
                        }
                        putJsonObject("brightness") {
                            put("type", "integer")
                            put("minimum", 1)
                            put("maximum", 100)
                            put("description", "亮度百分比 1 到 100，可选")
                        }
                        putJsonObject("color_temperature") {
                            put("type", "integer")
                            put("minimum", 2700)
                            put("maximum", 6500)
                            put("description", "色温 2700 到 6500，可选")
                        }
                        putJsonObject("color") { put("type", "string"); put("description", "灯带或彩灯颜色，英文色名如 red/blue/purple 或 #RRGGBB，可选") }
                    }
                    put("required", buildJsonArray { add(JsonPrimitive("device_name")) })
                },
            ),
            BulkLightIntent.toolDefinition(),
            RoomLightLevelIntent.toolDefinition(),
            LlmToolDefinition(
                name = "run_scene",
                description = "执行家中指定名称的 Aqara 场景或 AI 自定义场景",
                inputSchema = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {
                        putJsonObject("scene_name") { put("type", "string"); put("description", "场景名称，例如：会客模式、回家模式") }
                    }
                    put("required", buildJsonArray { add(JsonPrimitive("scene_name")) })
                },
            ),
            LlmToolDefinition(
                name = "list_home_devices",
                description = "查询当前家中所有设备（灯具、开关、传感器等）的最新状态和场景列表",
                inputSchema = buildJsonObject {
                    put("type", "object")
                    putJsonObject("properties") {}
                },
            ),
        ) + commonTools
    }

    private fun parseAiActions(rawArray: JsonArray?): List<AiSceneAction> = rawArray.orEmpty().mapNotNull { el ->
        val obj = el as? JsonObject ?: return@mapNotNull null
        val q = (obj["device_query"] as? JsonPrimitive)?.content?.trim().orEmpty()
        if (q.isEmpty()) return@mapNotNull null
        AiSceneAction(
            deviceQuery = q,
            roomName = (obj["room_name"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() },
            power = (obj["action"] as? JsonPrimitive)?.content?.trim()?.lowercase()?.takeIf { it == "on" || it == "off" },
            brightness = (obj["brightness"] as? JsonPrimitive)?.intOrNull,
            colorTempKelvin = (obj["color_temperature"] as? JsonPrimitive)?.intOrNull,
            color = (obj["color"] as? JsonPrimitive)?.content?.trim()?.takeIf { it.isNotBlank() },
            delayMinutes = ((obj["delay_minutes"] as? JsonPrimitive)?.intOrNull ?: 0).coerceIn(0, 720),
        )
    }

    private suspend fun executeAiActions(actions: List<AiSceneAction>): String {
        val immediate = actions.filter { it.delayMinutes <= 0 }
        val delayed = actions.filter { it.delayMinutes > 0 }
        val results = mutableListOf<String>()
        for (act in immediate) {
            results += executeSingleAiAction(act)
        }
        for (act in delayed) {
            val mins = act.delayMinutes
            results += "已预约 ${mins} 分钟后：${act.summary()}"
            viewModelScope.launch {
                delay(mins * 60_000L)
                executeSingleAiAction(act)
                homeNeedsStatusRefresh = true
            }
        }
        homeNeedsStatusRefresh = true
        return results.joinToString("；").ifBlank { "已完成" }
    }

    private suspend fun executeSingleAiAction(act: AiSceneAction): String {
        val targets = resolveTargetsForAiAction(act)
        if (targets.isEmpty()) return "未找到匹配「${act.roomName.orEmpty()}${act.deviceQuery}」的设备"
        val notes = mutableListOf<String>()
        for (binding in targets) {
            val display = prefs.customNames()[binding.stableId] ?: defaultCardName(binding.endpointName, binding.deviceName)
            val ops = mutableListOf<String>()
            val desiredPower = when (act.power) {
                "on" -> AqaraPower.ON
                "off" -> AqaraPower.OFF
                else -> if (act.brightness != null || act.colorTempKelvin != null || act.color != null) AqaraPower.ON else null
            }
            if (desiredPower != null) ops += directSetDevicePower(binding, desiredPower)
            if (act.brightness != null) {
                ops += if (directSetDeviceBrightness(binding, act.brightness)) "亮度${act.brightness}%" else "亮度失败"
            }
            if (act.colorTempKelvin != null) {
                ops += if (directSetDeviceColorTemp(binding, act.colorTempKelvin)) "色温${act.colorTempKelvin}K" else "色温失败"
            }
            if (!act.color.isNullOrBlank()) {
                ops += if (directSetDeviceColor(binding, act.color, act.color)) "颜色${act.color}" else "颜色失败"
            }
            notes += "$display(${ops.joinToString(",")})"
        }
        return notes.joinToString("、")
    }

    private fun resolveTargetsForAiAction(act: AiSceneAction): List<DeviceBinding> {
        val q = act.deviceQuery.trim()
        val room = act.roomName?.trim().orEmpty()
        val hidden = prefs.hiddenIds()
        val all = deviceBindings.values.filter { it.stableId !in hidden }
        val inRoom = if (room.isNotEmpty()) all.filter { it.roomName.equals(room, true) } else all
        if (q.contains("所有") || q.contains("全部") || q.equals("all_lights", true) || q.equals("all", true)) {
            val lights = inRoom.filter { it.isLight }
            return lights
        }
        val single = findDeviceBindingByQuery(if (room.isNotEmpty() && !q.contains(room, true)) "$room$q" else q, preferSwitchable = true)
        return listOfNotNull(single).filter { it in inRoom }
    }

    private suspend fun executeSmartHomeTool(
        proposal: LlmToolProposal,
        originalPrompt: String = "",
    ): String {
        val args = proposal.arguments
        return when (proposal.name) {
            "list_home_devices" -> readWholeHomeStatusNow()
            "get_current_location" -> formatCurrentLocationForLlm(force = true)
            LlmCurrentTime.TOOL_NAME -> LlmCurrentTime.executeTool()
            CalendarLlmTools.LIST_CALENDARS_TOOL -> withContext(Dispatchers.IO) {
                if (!deviceCalendarReader.hasReadPermission()) {
                    return@withContext deviceCalendarReader.permissionDeniedMessage()
                }
                val items = deviceCalendarReader.listCalendars()
                if (items.isEmpty()) "未找到可见的系统日历。"
                else items.joinToString("\n") { CalendarLlmTools.formatCalendarLine(it) }
            }
            CalendarLlmTools.READ_EVENTS_TOOL -> withContext(Dispatchers.IO) {
                if (!deviceCalendarReader.hasReadPermission()) {
                    return@withContext deviceCalendarReader.permissionDeniedMessage()
                }
                val query = CalendarLlmTools.parseEventsQuery(args, java.time.ZoneId.systemDefault())
                val events = deviceCalendarReader.queryEvents(query)
                if (events.isEmpty()) "指定时间范围内没有匹配的日历日程。"
                else events.joinToString("\n") {
                    CalendarLlmTools.formatEventLine(it, java.time.ZoneId.systemDefault())
                }
            }
            "save_memory_fact" -> {
                val s = (args["subject"] as? JsonPrimitive)?.content?.trim().orEmpty().ifBlank { "用户" }
                val r = (args["relation"] as? JsonPrimitive)?.content?.trim().orEmpty().ifBlank { "偏好" }
                val t = (args["target"] as? JsonPrimitive)?.content?.trim().orEmpty()
                val cat = (args["category"] as? JsonPrimitive)?.content?.trim().orEmpty().ifBlank { "偏好" }
                val detail = (args["detail"] as? JsonPrimitive)?.content?.trim().orEmpty()
                memoryTriplesMutable.value = memoryGraph.upsertTriple(s, r, t, cat, detail)
                appendChat(V3ChatRole.Tool, "🧠 已记住偏好：$s —[$r]→ $t")
                "已保存到偏好知识图谱：$s —[$r]→ $t"
            }
            "query_memory_graph" -> {
                val kw = (args["keyword"] as? JsonPrimitive)?.content?.trim().orEmpty()
                val found = memoryGraph.query(kw)
                if (found.isEmpty()) "知识图谱中暂无相关偏好记忆。"
                else found.joinToString("；") { it.displayLine() }
            }
            "create_ai_scene" -> {
                val name = (args["name"] as? JsonPrimitive)?.content?.trim().orEmpty()
                val desc = (args["description"] as? JsonPrimitive)?.content?.trim().orEmpty()
                val actions = parseAiActions(args["actions"] as? JsonArray)
                if (name.isEmpty() || actions.isEmpty()) return "请提供场景名称和至少一个设备动作。"
                val scene = AiCustomScene(name = name, description = desc, actions = actions)
                aiScenesMutable.value = aiStore.upsertScene(scene)
                val summary = actions.joinToString("；") { it.summary() }
                memoryTriplesMutable.value = memoryGraph.upsertTriple("用户", "自定义场景", name, "场景", summary)
                appendChat(V3ChatRole.Tool, "✦ 已创建 AI 场景「$name」：$summary")
                "已成功创建并保存 AI 场景「$name」（$summary），可在首页「场景及自动化」一键执行或语音触发。"
            }
            "propose_local_automation" -> {
                val description = (args["description"] as? JsonPrimitive)?.content?.trim().orEmpty()
                if (description.isEmpty()) return "请描述想要的自动化规则。"
                generatePhoneAutomationFromText(description)
                appendChat(V3ChatRole.Tool, "⚙ 已生成手机自动化预览，请在「记忆偏好/场景/自动化」页确认后才会保存。")
                return "已生成自动化预览。未经您确认不会保存或执行；请在弹窗中检查触发条件与动作。"
            }
            "create_automation" -> {
                val name = (args["name"] as? JsonPrimitive)?.content?.trim().orEmpty()
                val time = (args["time"] as? JsonPrimitive)?.content?.trim().orEmpty()
                val repeatDaily = (args["repeat_daily"] as? JsonPrimitive)?.booleanOrNull ?: true
                val wakeMsg = (args["wake_up_message"] as? JsonPrimitive)?.content?.trim()?.takeIf { it.isNotBlank() }
                val actions = parseAiActions(args["actions"] as? JsonArray)
                if (name.isEmpty() || !Regex("^\\d{1,2}:\\d{2}$").matches(time)) return "请提供自动化名称和 24 小时制时间（如 08:00）。"
                val normalizedTime = time.split(":").let { it[0].padStart(2, '0') + ":" + it[1].padStart(2, '0') }
                val rule = AiAutomationRule(
                    name = name,
                    timeHHmm = normalizedTime,
                    repeatDaily = repeatDaily,
                    enabled = true,
                    wakeUpMessage = wakeMsg,
                    actions = actions,
                )
                aiAutomationsMutable.value = aiStore.upsertAutomation(rule)
                val summary = actions.joinToString("；") { it.summary() }
                memoryTriplesMutable.value = memoryGraph.upsertTriple("用户", "定时自动化", "$name@$normalizedTime", "作息", summary)
                appendChat(V3ChatRole.Tool, "⏰ 已创建定时自动化「$name」($normalizedTime)：$summary")
                "已创建定时自动化「$name」（${if (repeatDaily) "每天" else "单次"} $normalizedTime：$summary），可在首页「场景及自动化」中查看、开关或立即测试。"
            }
            "run_scene" -> {
                val query = (args["scene_name"] as? JsonPrimitive)?.content?.trim().orEmpty()
                if (query.isBlank()) return "【已拒绝】请说明场景名称。"
                if (syncedScenes.isEmpty()) loadScenesInternal()
                val names = aiScenesMutable.value.map { it.name } + syncedScenes.map { it.name }
                val exact = names.filter { it.equals(query, true) }
                val chosen = (if (exact.isNotEmpty()) exact else names.filter {
                    it.isNotBlank() && (it.contains(query, true) || query.contains(it, true))
                }).singleOrNull() ?: return "【已拒绝】请提供唯一的场景全名。"
                val aiMatch = aiScenesMutable.value.singleOrNull { it.name == chosen }
                if (aiMatch != null) {
                    val res = executeAiActions(aiMatch.actions)
                    appendChat(V3ChatRole.Tool, "✦ 已执行 AI 场景「${aiMatch.name}」：$res")
                    return "已执行 AI 场景「${aiMatch.name}」：$res"
                }
                val target = syncedScenes.singleOrNull { it.name == chosen }
                    ?: return "未找到名称匹配「$query」的场景。"
                val ok = runSceneInternal(target)
                if (ok) {
                    homeNeedsStatusRefresh = true
                    syncAllDeviceStatusesInBackground()
                }
                appendChat(V3ChatRole.Tool, if (ok) "✓ 已执行场景「${target.name}」" else "✕ 执行场景「${target.name}」失败")
                if (ok) "已成功执行场景「${target.name}」。" else "执行场景「${target.name}」失败。"
            }
            LocalOperationLogTool.TOOL_NAME -> {
                LocalOperationLogTool.execute(operationLogStore, args)
            }
            BulkLightIntent.TOOL_NAME, RoomLightLevelIntent.TOOL_NAME ->
                "【已拒绝】批量控制需要本轮已核实的目标。"
            "control_light" -> {
                val query = (args["device_name"] as? JsonPrimitive)?.content?.trim().orEmpty()
                val rawAction = (args["action"] as? JsonPrimitive)?.content?.trim()?.lowercase()
                val rawBrightness = (args["brightness"] as? JsonPrimitive)?.intOrNull
                val rawKelvin = (args["color_temperature"] as? JsonPrimitive)?.intOrNull
                val rawColor = (args["color"] as? JsonPrimitive)?.content?.trim()
                val sanitized = LlmDeviceControlPolicy.sanitizeLightControlArgs(
                    action = rawAction,
                    brightness = rawBrightness,
                    colorTempKelvin = rawKelvin,
                    color = rawColor,
                    userPrompt = originalPrompt,
                )
                val action = sanitized.action
                val brightness = sanitized.brightness
                val kelvin = sanitized.colorTempKelvin
                val color = sanitized.color

                val targets = if (LlmDeviceControlPolicy.isAllLightsQuery(query, originalPrompt, action)) {
                    val hidden = prefs.hiddenIds()
                    val allLights = deviceBindings.values.filter { it.isLight && it.stableId !in hidden }
                    if (allLights.isEmpty()) return "家中暂无可控灯具设备。"
                    if (action == "off") {
                        val openOrUnknown = allLights.filter { deviceStatusesByKey[it.key]?.power != AqaraPower.OFF }
                        if (openOrUnknown.isEmpty()) {
                            val alreadyOff = "家中所有灯具均已处于关闭状态。"
                            appendChat(V3ChatRole.Tool, "✦ $alreadyOff")
                            return alreadyOff
                        }
                        openOrUnknown
                    } else {
                        allLights
                    }
                } else {
                    val single = findDeviceBindingByQuery(query, preferSwitchable = true)
                        ?: return "【已拒绝】无法唯一确定「$query」，请说明房间和具体设备名。"
                    listOf(single)
                }

                val perLightSummaries = targets.mapNotNull { binding ->
                    val displayName = prefs.customNames()[binding.stableId]
                        ?: defaultCardName(binding.endpointName, binding.deviceName)
                    val notes = mutableListOf<String>()
                    if (action == "on" || action == "off") {
                        val desired = if (action == "on") AqaraPower.ON else AqaraPower.OFF
                        notes += directSetDevicePower(binding, desired)
                    }
                    if (action != "off" && brightness != null) {
                        val ok = directSetDeviceBrightness(binding, brightness)
                        notes += if (ok) "亮度已调至 ${brightness.coerceIn(1, 100)}%" else "亮度调节暂无法确认"
                    }
                    if (action != "off" && kelvin != null) {
                        val ok = directSetDeviceColorTemp(binding, kelvin)
                        notes += if (ok) "色温已调至 ${kelvin.coerceIn(2700, 6500)}K" else "色温调节暂无法确认"
                    }
                    if (action != "off" && !color.isNullOrBlank()) {
                        val ok = directSetDeviceColor(binding, color, fallbackName = color)
                        notes += if (ok) "颜色已调至 $color" else "颜色调节失败"
                    }
                    if (notes.isEmpty()) null else "「$displayName」：" + notes.joinToString("，")
                }
                if (perLightSummaries.isEmpty()) return "未提供有效的设备控制参数（开关、亮度、色温或颜色）。"
                homeNeedsStatusRefresh = true
                syncAllDeviceStatusesInBackground()
                val summary = perLightSummaries.joinToString("；")
                appendChat(V3ChatRole.Tool, "✦ $summary")
                if (LlmDeviceControlPolicy.toolResultLooksLikeFailure(summary)) {
                    "【设备控制未确认成功】$summary"
                } else {
                    summary
                }
            }
            else -> "不支持的工具：${proposal.name}"
        }
    }

    private var lightFocus: LightCommands.Focus? = null
    private var roomLightFocus: ModelLightTurn.RoomFocus? = null
    private var lightEpoch = 0L

    private fun clearLightFocus() {
        lightEpoch++
        lightFocus = null
        roomLightFocus = null
    }

    private fun candidates(lightsOnly: Boolean): List<LightCommands.Candidate> {
        val names = prefs.customNames()
        val hidden = prefs.hiddenIds()
        return deviceBindings.values.filter {
            it.stableId !in hidden && (it.isLight || (!lightsOnly && it.switchable))
        }.map {
            LightCommands.Candidate(it.key, it.roomName, listOfNotNull(
                names[it.stableId], defaultCardName(it.endpointName, it.deviceName), it.deviceName,
            ))
        }
    }

    private fun findDeviceBindingByQuery(query: String, preferSwitchable: Boolean = false): DeviceBinding? {
        val key = LightCommands.resolve(query, candidates(lightsOnly = !preferSwitchable)) ?: return null
        return deviceBindings[key]
    }

    private class LightDispatch(
        val request: ModelLightTurn,
        val epoch: Long,
        val bindings: Map<String, DeviceBinding> = emptyMap(),
        val previous: LightCommands.Focus? = null,
        val before: Int? = null,
        val relativeBrightness: Boolean = false,
    ) {
        // Claimed synchronously, before the first suspension, including in O5's launched calls.
        var claimed = false
    }

    private fun visibleLightRoster(): List<BulkLightDevice> {
        val customNames = prefs.customNames()
        val hidden = prefs.hiddenIds()
        return deviceBindings.values.filter { it.isLight && it.stableId !in hidden }.map { b ->
            val display = customNames[b.stableId] ?: defaultCardName(b.endpointName, b.deviceName)
            BulkLightDevice(
                id = b.key,
                roomName = b.roomName,
                names = listOf(display, b.endpointName, b.deviceName).filter { it.isNotBlank() }.distinct(),
                isLight = true,
                primaryName = display.ifBlank { b.deviceName },
            )
        }
    }

    /** Bind only the latest user turn, before model inference. No command is dispatched here. */
    private fun prepareLightTurn(prompt: String): LightDispatch? {
        val previous = lightFocus
        val previousRoom = roomLightFocus
        clearLightFocus()
        val now = SystemClock.elapsedRealtime()
        val request = ModelLightTurn.resolve(
            prompt, now, previousRoom, previous, visibleLightRoster(),
            latestSnapshot?.rooms?.map { it.name }.orEmpty(),
        ) ?: return null
        fun clarify(message: String) = LightDispatch(ModelLightTurn.Clarify(message), lightEpoch)
        if (request is ModelLightTurn.Clarify) return LightDispatch(request, lightEpoch)
        if (!AppSessionReadiness.credentialUsable(state.value.aqara) || latestSnapshot?.homes.isNullOrEmpty() || deviceBindings.isEmpty()) {
            return clarify("请先连接 Aqara 并同步家庭设备。")
        }
        if (request is ModelLightTurn.Batch) {
            val bound = deviceBindings.filterKeys { it in request.targets }
            if (bound.size != request.targets.size || bound.values.distinctBy { it.catalogId }.size != bound.size) return clarify("灯具已变化，请重新指定范围。")
            return LightDispatch(request, lightEpoch, bound)
        }
        val command = (request as ModelLightTurn.Single).command
        val key = LightCommands.resolve(command.target, candidates(lightsOnly = true), exact = true)
            ?: return clarify("无法唯一确定「${command.target}」，请说出房间和完整灯名。")
        val binding = deviceBindings[key] ?: return clarify("设备列表已更新，请重新指定灯名。")
        val before = deviceStatusesByKey[key]?.brightnessPercent
        if (LightCommands.isRelative(prompt)) {
            if (binding.stableId != previous?.id) return clarify("目标已变化，请重新指定灯名。")
            if (command.percent != null && before != previous?.brightness) return clarify("当前亮度有变化，请直接指定目标亮度。")
        }
        return LightDispatch(
            request, lightEpoch, mapOf(key to binding), previous, before,
            relativeBrightness = LightCommands.isRelative(prompt) && command.percent != null,
        )
    }

    private fun currentLightTurn(turn: LightDispatch): Boolean {
        if (turn.epoch != lightEpoch || !AppSessionReadiness.credentialUsable(state.value.aqara)) return false
        val hidden = prefs.hiddenIds()
        if (turn.bindings.values.any { deviceBindings[it.key] != it || it.stableId in hidden }) return false
        return when (val request = turn.request) {
            is ModelLightTurn.Batch ->
                (request.scope.room == null || latestSnapshot?.rooms?.count { it.name.trim() == request.scope.room } == 1) &&
                    BulkLightIntent.plan(request.scope, visibleLightRoster()).actions.map { it.deviceId }.toSet() == request.targets
            is ModelLightTurn.Single -> LightCommands.resolve(
                request.command.target, candidates(lightsOnly = true), exact = true,
            ) == turn.bindings.keys.singleOrNull()
            is ModelLightTurn.Clarify -> false
        }
    }

    private suspend fun dispatchModelLight(
        turn: LightDispatch,
        proposal: LlmToolProposal,
    ): ToolExecutionOutcome {
        if (turn.claimed || !turn.request.accepts(proposal) || !currentLightTurn(turn) ||
            (turn.relativeBrightness && deviceStatusesByKey[turn.bindings.keys.single()]?.brightnessPercent != turn.before)
        ) {
            return ToolExecutionOutcome.Failed("本轮灯具范围、参数或设备状态不匹配，未执行。")
        }
        val names = prefs.customNames()
        if (turn.bindings.values.any { b ->
                !b.isLight || LlmDeviceControlPolicy.containsHighRiskIndicator(
                    proposal.arguments, listOfNotNull(b.deviceName, b.endpointName, names[b.stableId]).joinToString(" "), b.deviceType,
                )
            }
        ) return ToolExecutionOutcome.Failed("目标包含非普通灯具或高风险设备，请单独核对。")
        turn.claimed = true
        return when (val request = turn.request) {
            is ModelLightTurn.Clarify -> ToolExecutionOutcome.Failed(request.reason)
            is ModelLightTurn.Batch -> {
                val outcome = if (request.level != null) runRoomLightLevel(request.level) else runBulkLight(request.scope)
                if (outcome !is ToolExecutionOutcome.Failed && currentLightTurn(turn)) {
                    roomLightFocus = request.focus(SystemClock.elapsedRealtime())
                }
                outcome
            }
            is ModelLightTurn.Single -> {
                val binding = turn.bindings.values.single()
                val result = verifiedSingleLight(binding, proposal.arguments)
                if (result is ToolExecutionOutcome.Success && result.verified &&
                    request.command.power != "off" && currentLightTurn(turn)
                ) {
                    val now = SystemClock.elapsedRealtime()
                    val old = turn.previous?.takeIf { it.id == binding.stableId && now - it.time in 0L..90_000L }
                    lightFocus = LightCommands.Focus(
                        binding.stableId, request.command.target, now,
                        deviceStatusesByKey[binding.key]?.brightnessPercent,
                        if (request.command.percent != null) turn.before else old?.previous,
                    )
                }
                result
            }
        }
    }

    /** One checked write, no model retry even on timeout or missing readback. */
    private suspend fun verifiedSingleLight(binding: DeviceBinding, args: JsonObject): ToolExecutionOutcome {
        val epoch = lightEpoch
        val stored = withContext(Dispatchers.IO) { secrets.load("aqara") }
        if (stored !is ProviderSecretStore.ReadResult.Available) return ToolExecutionOutcome.Failed("未配置 Aqara")
        val credentials = McpCredentialProvider { id -> if (id == AqaraMcp.serverId) stored.value else null }
        val controller = AqaraDeviceController(SdkMcpSessionFactory(receiveServerEvents = false), credentials)
        var attempt = LocalExecutionAttempt.PRE_DISPATCH
        try {
            val live = controller.discoverAll() ?: return ToolExecutionOutcome.Failed("未能核对灯具目录，未执行。")
            val ep = exactLightEndpoint(live, binding)?.id ?: return ToolExecutionOutcome.Failed("未匹配到唯一的灯具端点。")
            if (epoch != lightEpoch || deviceBindings[binding.key] != binding || binding.stableId in prefs.hiddenIds()) {
                return ToolExecutionOutcome.Failed("设备已变化，请重新指定灯名。")
            }
            val level = (args["brightness"] as? JsonPrimitive)?.intOrNull
            val kelvin = (args["color_temperature"] as? JsonPrimitive)?.intOrNull
            val action = (args["action"] as? JsonPrimitive)?.content
            fun current() = epoch == lightEpoch && deviceBindings[binding.key] == binding &&
                binding.stableId !in prefs.hiddenIds() &&
                AppSessionReadiness.credentialUsable(state.value.aqara)
            attempt = LocalExecutionAttempt.DELIVERY_UNKNOWN
            val dispatch = SystemClock.elapsedRealtime()
            var writesDone = 0L
            val result = when {
                action == "on" && (level != null || kelvin != null) ->
                    controller.turnOnWithSettingsVerified(
                        ep, level, kelvin,
                        stillCurrent = ::current,
                        onWritesFinished = { writesDone = SystemClock.elapsedRealtime() },
                    )
                level != null -> controller.setBrightnessVerified(ep, level)
                kelvin != null -> controller.setColorTemperatureVerified(ep, kelvin)
                action == "on" -> controller.setPowerVerified(ep, AqaraPower.ON, strictIdentity = true, stillCurrent = ::current)
                action == "off" -> controller.setPowerVerified(ep, AqaraPower.OFF, strictIdentity = true, stillCurrent = ::current)
                else -> return ToolExecutionOutcome.Failed("缺少灯光操作参数")
            }
            if (writesDone != 0L) {
                android.util.Log.i("AqaraPerformance", "light writesMs=${writesDone - dispatch} readbackMs=${SystemClock.elapsedRealtime() - writesDone}")
            }
            val verified = result.outcome == DeviceVerifyOutcome.VERIFIED && result.actualStatus?.online == true
            if (verified) attempt = LocalExecutionAttempt.READBACK_VERIFIED
            if (epoch == lightEpoch && deviceBindings[binding.key] == binding) {
                result.actualStatus?.let { updated ->
                    pendingPowerWriteByKey.remove(binding.key)
                    val prev = deviceStatusesByKey[binding.key]
                    deviceStatusesByKey[binding.key] = updated.copy(
                        brightnessPercent = updated.brightnessPercent ?: prev?.brightnessPercent,
                        colorTempKelvin = updated.colorTempKelvin ?: prev?.colorTempKelvin,
                    )
                    rebuildHomeFromSnapshot()
                }
                if (!verified) syncAllDeviceStatusesInBackground()
                if (verified && action != null && prefs.proactiveIntelligencePrefs().enabled) {
                    com.aqaraassistant.app.proactive.ProactiveOperationLogger.logDeviceControl(
                        getApplication(), AiSceneAction(binding.deviceName, binding.roomName, action),
                    )
                }
            }
            val msg = "「" + (args["device_name"] as? JsonPrimitive)?.content + "」" + result.message
            return when (result.outcome) {
                DeviceVerifyOutcome.VERIFIED -> if (verified) ToolExecutionOutcome.Success(msg)
                    else ToolExecutionOutcome.SubmittedUnconfirmed("设备离线或缺少回读，未能确认本次控制。")
                DeviceVerifyOutcome.SUBMITTED_UNCONFIRMED -> ToolExecutionOutcome.SubmittedUnconfirmed(msg)
                else -> ToolExecutionOutcome.Failed(msg)
            }
        } catch (c: CancellationException) {
            throw c
        } catch (_: Exception) {
            return ToolExecutionOutcome.OutcomeUnknown("暂时无法确认设备状态，请检查后再试。")
        } finally {
            historyMutable.update { it.recordManualDeviceControl(attempt) }
            withContext(NonCancellable) { controller.close() }
        }
    }

    /** Called only after a model proposal matches the current user's room, ON and exact percentage. */
    private suspend fun runRoomLightLevel(
        command: com.aqaraassistant.agent.RoomLightLevelCommand,
    ): ToolExecutionOutcome {
        val snapshot = latestSnapshot ?: return ToolExecutionOutcome.Failed("请先同步家庭和设备。")
        val epoch = lightEpoch
        val hidden = prefs.hiddenIds()
        val names = prefs.customNames()
        val targets = deviceBindings.values.filter {
            it.roomName == command.room && it.isLight && it.stableId !in hidden
        }
        val bound = targets.associateBy { it.catalogId }
        if (bound.isEmpty() || bound.size != targets.size) {
            return ToolExecutionOutcome.Failed("指定房间没有可唯一识别的可见灯具，请检查设备目录。")
        }
        val labels = bound.mapValues { (_, binding) ->
            val name = names[binding.stableId] ?: defaultCardName(binding.endpointName, binding.deviceName)
            LlmDeviceControlPolicy.redactSecrets(name.ifBlank { binding.deviceName })
                .filterNot { it.isISOControl() || it == '<' || it == '>' }.take(48)
        }
        if (targets.any {
                LlmDeviceControlPolicy.containsHighRiskIndicator(
                    JsonObject(emptyMap()), listOf(it.deviceName, it.endpointName, labels[it.catalogId]).joinToString(" "), it.deviceType,
                )
            }) return ToolExecutionOutcome.Failed("房间内含需单独确认的设备，未执行批量控制。")
        fun current(): Boolean {
            if (latestSnapshot !== snapshot || epoch != lightEpoch) return false
            val nowHidden = prefs.hiddenIds()
            return targets.all { deviceBindings[it.key] == it && it.stableId !in nowHidden }
        }
        val stored = withContext(Dispatchers.IO) { secrets.load("aqara") }
        if (stored !is ProviderSecretStore.ReadResult.Available) return ToolExecutionOutcome.Failed("未配置 Aqara。")
        if (!current()) return ToolExecutionOutcome.Failed("家庭或设备已变化，请重新指定。")
        val credentials = McpCredentialProvider { id -> if (id == AqaraMcp.serverId) stored.value else null }
        val controller = AqaraDeviceController(SdkMcpSessionFactory(receiveServerEvents = false), credentials)
        deviceSyncJob?.cancel() // An older background poll must not overwrite the independent readback.
        homeNeedsStatusRefresh = true
        return try {
            com.aqaraassistant.app.aqaramcp.RoomLightLevelExecution.execute(
                command = command,
                snapshot = snapshot,
                visible = labels,
                controller = controller,
                stillCurrent = ::current,
                onStatus = { id, status ->
                    val key = bound.getValue(id).key
                    pendingPowerWriteByKey.remove(key)
                    deviceStatusesByKey[key] = status
                    rebuildHomeFromSnapshot()
                },
                onAudit = { attempt -> historyMutable.update { it.recordManualDeviceControl(attempt) } },
            )
        } finally {
            withContext(NonCancellable) { controller.close() }
        }
    }

    private fun exactLightEndpoint(
        live: List<AqaraDeviceEndpoint>,
        binding: DeviceBinding,
    ): AqaraDeviceEndpoint? = live.singleOrNull { it.matchesCatalogId(binding.catalogId) }?.takeIf {
        it.isLightType() && it.deviceName == binding.deviceName && it.endpointName == binding.endpointName &&
            it.deviceType.equals(binding.deviceType, ignoreCase = true) &&
            (it.roomName == binding.roomName || (it.roomName.isBlank() && binding.roomName == "未分配房间"))
    }

    private suspend fun runBulkLight(command: BulkLightCommand): ToolExecutionOutcome {
        val snapshot = latestSnapshot ?: return ToolExecutionOutcome.Failed("请先同步家庭和设备。")
        val epoch = lightEpoch
        val plan = BulkLightIntent.plan(command, visibleLightRoster())
        if (plan.actions.isEmpty()) return ToolExecutionOutcome.Failed("没有找到可控制的灯具。")
        val bound = plan.actions.associate { action ->
            action.deviceId to (deviceBindings[action.deviceId]
                ?: return ToolExecutionOutcome.Failed("灯具已变化，请重新指定。"))
        }
        fun current(): Boolean {
            if (epoch != lightEpoch || latestSnapshot !== snapshot) return false
            val hidden = prefs.hiddenIds()
            return bound.values.all { deviceBindings[it.key] == it && it.stableId !in hidden }
        }
        val stored = withContext(Dispatchers.IO) { secrets.load("aqara") }
        if (stored !is ProviderSecretStore.ReadResult.Available) return ToolExecutionOutcome.Failed("未配置 Aqara。")
        val credentials = McpCredentialProvider { id -> if (id == AqaraMcp.serverId) stored.value else null }
        val controller = AqaraDeviceController(SdkMcpSessionFactory(receiveServerEvents = false), credentials)
        deviceSyncJob?.cancel()
        homeNeedsStatusRefresh = true
        return try {
            val live = controller.discoverAll() ?: return ToolExecutionOutcome.Failed("未能核对灯具目录，未执行。")
            if (!current()) return ToolExecutionOutcome.Failed("家庭或设备已变化，未执行。")
            val endpoints = bound.mapValues { (_, binding) -> exactLightEndpoint(live, binding) }
            val desired = if (command.power == BulkPower.ON) AqaraPower.ON else AqaraPower.OFF
            var unknown = false
            val report = BulkLightBatch.execute(plan) { action ->
                coroutineContext.ensureActive()
                val binding = bound.getValue(action.deviceId)
                val endpoint = endpoints[action.deviceId]
                    ?: return@execute BulkLightWriteResult(false, true, "无法唯一核对灯具，未操作")
                if (!current()) return@execute BulkLightWriteResult(false, true, "设备已变化，未操作")
                var attempt = LocalExecutionAttempt.DELIVERY_UNKNOWN
                try {
                    val result = controller.setPowerVerified(endpoint.id, desired, strictIdentity = true, stillCurrent = ::current)
                    val status = result.actualStatus
                    if (current() && status != null) {
                        pendingPowerWriteByKey.remove(binding.key)
                        deviceStatusesByKey[binding.key] = status
                        rebuildHomeFromSnapshot()
                    }
                    val verified = result.outcome == DeviceVerifyOutcome.VERIFIED &&
                        status?.online == true && status.power == desired
                    if (verified) attempt = LocalExecutionAttempt.READBACK_VERIFIED
                    val noAck = result.outcome == DeviceVerifyOutcome.FAILED
                    if (noAck) unknown = true
                    val detail = if (!verified && result.outcome == DeviceVerifyOutcome.VERIFIED)
                        "设备离线或状态不匹配" else result.message
                    BulkLightWriteResult(verified, noAck, detail)
                } finally {
                    historyMutable.update { it.recordManualDeviceControl(attempt) }
                }
            }
            val summary = report.summary()
            when {
                unknown -> ToolExecutionOutcome.OutcomeUnknown(summary)
                report.results.all { it.write.verified } -> ToolExecutionOutcome.Success(summary)
                report.results.all { it.write.failed } -> ToolExecutionOutcome.Failed(summary)
                else -> ToolExecutionOutcome.SubmittedUnconfirmed(summary)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            ToolExecutionOutcome.OutcomeUnknown("批量操作结果未知，已停止后续操作，请先检查灯具状态。")
        } finally {
            withContext(NonCancellable) { controller.close() }
        }
    }

    /**
     * Read-only fast path. Use a single controller, and report only status reads made
     * during this request (not the UI's cached/optimistic power state).
     */
    private suspend fun readWholeHomeStatusNow(lightsOnly: Boolean = false): String {
        val started = SystemClock.elapsedRealtime()
        val snapshot = deviceBindings.toMap()
        val hidden = prefs.hiddenIds()
        val visible = snapshot.values.filter { it.stableId !in hidden && (!lightsOnly || it.isLight) }
        if (lightsOnly && visible.isEmpty()) return HomeStatusIntent.summarizeLights(emptyList(), false)
        if (visible.isEmpty()) return "当前没有已同步的可见设备，请先连接家庭并同步设备。"
        val stored = withContext(Dispatchers.IO) { secrets.load("aqara") }
        if (stored !is ProviderSecretStore.ReadResult.Available) return "【结果未知】未配置 Aqara 凭据，无法查询实时设备状态。"
        val names = prefs.customNames()
        val credentials = McpCredentialProvider { id -> if (id == AqaraMcp.serverId) stored.value else null }
        val controller = AqaraDeviceController(SdkMcpSessionFactory(receiveServerEvents = false), credentials)
        val fresh = mutableMapOf<String, AqaraDeviceStatus>()
        val completed = try {
            kotlinx.coroutines.withTimeoutOrNull(12_000L) {
                val endpoints = controller.discoverAll()
                if (endpoints != null) {
                    val matched = visible.mapNotNull { binding ->
                        val exact = endpoints.filter { it.matchesCatalogId(binding.catalogId) }
                        val ep = if (exact.isNotEmpty()) exact.singleOrNull() else endpoints.filter {
                            it.deviceName == binding.deviceName && it.endpointName == binding.endpointName &&
                                (binding.roomName.isEmpty() || it.roomName == binding.roomName)
                        }.singleOrNull()
                        ep?.let { binding.key to it.id }
                    }
                    // Reject ambiguous mappings before issuing reads. Up to six endpoints per
                    // MCP call, to avoid one request and one model pass for every device.
                    val unique = matched.groupBy { it.second }.values.mapNotNull { it.singleOrNull() }
                    for (batch in unique.chunked(6)) {
                        coroutineContext.ensureActive()
                        val statuses = try {
                            kotlinx.coroutines.withTimeoutOrNull(4_000L) {
                                controller.readStatuses(batch.map { it.second })
                            }.orEmpty()
                        } catch (c: CancellationException) {
                            throw c
                        } catch (_: Exception) {
                            emptyMap()
                        }
                        for ((key, endpoint) in batch) {
                            statuses[endpoint]?.let { fresh[key] = it }
                        }
                    }
                }
                true
            }
        } catch (c: CancellationException) {
            throw c
        } catch (_: Exception) {
            false
        } finally {
            withContext(NonCancellable) { controller.close() }
        }
        if (deviceBindings != snapshot) return "【结果未知】查询期间家庭设备列表发生变化，请重新查询。"
        if (lightsOnly) {
            android.util.Log.i("AqaraPerformance", "lightsQuery totalMs=${SystemClock.elapsedRealtime() - started}")
            return HomeStatusIntent.summarizeLights(visible.map { binding ->
                val name = names[binding.stableId] ?: defaultCardName(binding.endpointName, binding.deviceName)
                val display = if (name.startsWith(binding.roomName)) name else binding.roomName + name
                val power = fresh[binding.key]?.takeIf { it.online }?.power
                HomeStatusIntent.Light(display, power?.let { it == AqaraPower.ON })
            }, timedOut = completed == null)
        }
        return HomeStatusIntent.summarize(
            visible.map { binding ->
                HomeStatusIntent.Reading(
                    binding.roomName,
                    names[binding.stableId] ?: defaultCardName(binding.endpointName, binding.deviceName),
                    fresh[binding.key]?.summary,
                )
            },
            timedOut = completed == null,
        )
    }

    private suspend fun executeLlmWithHomeTools(
        prompt: String,
        forVoice: Boolean,
        approvedConfirmationId: String? = null,
        onLightReply: (() -> Unit)? = null,
    ): String {
        localPreparation?.cancel()
        val lightTurn = prepareLightTurn(prompt)
        val lightRequest = lightTurn?.request
        fun lightReply(reply: String): String {
            onLightReply?.invoke()
            if (!forVoice) appendChat(V3ChatRole.Assistant, reply)
            return reply
        }
        if (lightRequest is ModelLightTurn.Clarify) return lightReply(lightRequest.reason)
        val unboundGroup = lightRequest == null && ModelLightTurn.ambiguousGroup(prompt)
        val lightsOnly = HomeStatusIntent.asksLightsOn(prompt)
        if (lightsOnly || HomeStatusIntent.matches(prompt)) {
            val report = readWholeHomeStatusNow(lightsOnly)
            if (lightsOnly) onLightReply?.invoke()
            if (!forVoice) appendChat(V3ChatRole.Assistant, report)
            return report
        }

        if (approvedConfirmationId == null && state.value.modelRunMode in setOf(ModelRunMode.ON_DEVICE, ModelRunMode.HYBRID)) {
            LocalChatPolicy.capabilityReply(
                prompt,
                com.aqaraassistant.app.readiness.AppSessionReadiness.credentialUsable(state.value.aqara),
                deviceBindings.isNotEmpty(),
            )?.let { reply ->
                if (!forVoice) appendChat(V3ChatRole.Assistant, reply)
                return reply
            }
        }
        restoreLocalModel()?.let { loading ->
            mutable.update { it.copy(assistantHint = "正在恢复端侧模型，加载后将继续回答…") }
            loading.join()
        }
        val snap = state.value
        val activeProfile = activeTextProfile()
        val activeCloudStatus = activeProfile?.let { snap.textModelStatusById[it.id] } ?: V3CredentialStatus.NotConfigured
        val localSpec = localModelManager.activeModelSpec()
        val routeDecision = ModelRunModePolicy.decide(
            mode = snap.modelRunMode,
            localModelLoaded = localSpec != null && localModelsState.value.activeLoadedModelId != null,
            loadedLocalModelId = localModelsState.value.activeLoadedModelId,
            loadedLocalModelName = localSpec?.displayName,
            activeCloudProfile = activeProfile,
            activeCloudStatus = activeCloudStatus,
            hybridAllowCloudFallback = snap.hybridAllowCloudFallback,
        )

        var client: LlmGateway
        var modelName: String
        var modelLabel: String
        var toolsEnabled: Boolean
        var toolProtocol = TextModelProtocol.OPENAI_COMPATIBLE
        var isHybridFallback = false
        var activeCloudProfileUsed: TextModelProfile? = null

        when (routeDecision) {
            is ModelRouteDecision.Unavailable -> return routeDecision.reason
            is ModelRouteDecision.UseLocal -> {
                val localGateway = localModelManager.activeGatewayOrNull()
                    ?: return "本地 MiniCPM 模型已卸载或不可用，请重新加载。"
                client = localGateway
                modelName = routeDecision.modelId
                modelLabel = routeDecision.modelDisplayName
                toolsEnabled = localGateway.capabilities.supportsTools
            }
            is ModelRouteDecision.UseCloud -> {
                val profile = routeDecision.profile
                val stored = withContext(Dispatchers.IO) { secrets.load(profile.secretStorageKey()) }
                coroutineContext.ensureActive()
                val secret = (stored as? ProviderSecretStore.ReadResult.Available)?.value
                    ?: return "请先到「我的」配置 ${profile.name} 的 API Key。"
                client = openTextModelGateway(profile) { secret }
                modelName = profile.model
                modelLabel = profile.name
                toolsEnabled = textModelSupportsTools(profile)
                toolProtocol = profile.protocol
                isHybridFallback = routeDecision.isHybridFallback
                activeCloudProfileUsed = profile
            }
        }

        val plainChat = lightRequest == null && client.capabilities.isLocal && approvedConfirmationId == null &&
            LocalChatPolicy.plainChat(prompt) && !ToolSelector.mayNeedTools(prompt)
        if (plainChat) toolsEnabled = false
        val homeTools = if (toolsEnabled) smartHomeToolDefinitions() else emptyList()
        val hostOnly = ToolSelector.isHostOnlyRequest(prompt)
        val allowRemoteTools = lightRequest == null && !unboundGroup
        val aqaraTools = if (toolsEnabled && !hostOnly && allowRemoteTools &&
            com.aqaraassistant.app.readiness.AppSessionReadiness.credentialUsable(state.value.aqara)
        ) {
            withContext(Dispatchers.IO) {
                aqaraMcpChatRuntime.loadLlmToolDefinitions(secrets, toolProtocol)
            }
        } else {
            emptyList()
        }
        val customTools = if (toolsEnabled && !hostOnly && allowRemoteTools) {
            com.aqaraassistant.app.custommcp.CustomMcpLlmBridge.toLlmDefinitions(
                state.value.customMcpServers,
                customMcpSchemaMap,
            )
        } else {
            emptyList()
        }
        val (mergedTools, toolsLimitNote) = if (toolsEnabled) {
            LlmToolAggregate.truncateForModel(homeTools, aqaraTools, customTools)
        } else {
            emptyList<LlmToolDefinition>() to null
        }
        val enabledCustomCount = customTools.size
        if (enabledCustomCount > com.aqaraassistant.app.custommcp.CustomMcpLimits.MAX_ENABLED_TOOLS) {
            mutable.update {
                it.copy(assistantHint = "第三方 MCP 工具过多（$enabledCustomCount），建议减少启用数量。")
            }
        }
        val isLocalClient = client.capabilities.isLocal
        val historyMessages = mutableListOf<LlmMessage>(
            LlmMessage.System(
                if (lightRequest != null) lightRequest.systemInstruction()
                else if (plainChat) LocalChatPolicy.SYSTEM else if (hostOnly) {
                    "只使用本轮提供的工具，简短中文回答。保存偏好须明确请求并核实结果，不执行设备操作。"
                } else if (isLocalClient) {
                    buildString {
                        append(buildCompactLocalHomeContextPrompt(prompt))
                        if (forVoice) append(" 适合语音简短播报。")
                    }
                } else {
                    buildString {
                        append(buildHomeContextPrompt(prompt))
                        toolsLimitNote?.let { append(" ").append(it) }
                        append(
                            if (customTools.isNotEmpty()) {
                                " 第三方 MCP 工具仅用于检索与数据处理，不得用于操控家中设备。"
                            } else {
                                ""
                            },
                        )
                        if (forVoice) {
                            append(" 请用自然口语化的简短中文回复，适合语音对话朗读。")
                            append(" ")
                            append(LlmDeviceControlPolicy.SYSTEM_TOOL_DISCIPLINE)
                        }
                    }
                },
            ),
        )
        val recent = if (lightRequest != null) emptyList() else chatMessages.value.dropLast(1).takeLast(if (isLocalClient) 4 else 8)
        for (m in recent) {
            when (m.role) {
                V3ChatRole.User -> historyMessages += LlmMessage.User(m.text)
                V3ChatRole.Assistant -> if (m.text.isNotBlank()) historyMessages += LlmMessage.Assistant(m.text)
                V3ChatRole.Tool -> Unit
            }
        }
        historyMessages += LlmMessage.User(prompt)

        val owned: AutoCloseable? = client as? AutoCloseable
        var currentBubbleId = -1L
        try {
            val isLocal = isLocalClient
            val selectedTools = if (toolsEnabled && client.capabilities.supportsTools) {
                lightRequest?.select(homeTools) ?: ToolSelector.selectToolsForPrompt(
                    prompt = prompt,
                    allTools = if (unboundGroup) mergedTools.filterNot { LlmDeviceControlPolicy.isDeviceWriteTool(it.name) } else mergedTools,
                    isLocalModel = isLocal,
                    maxLocalTools = ToolSelector.LOCAL_LIMIT,
                    maxCloudTools = LlmToolAggregate.MAX_TOTAL_LLM_TOOLS,
                )
            } else {
                emptyList()
            }
            if (lightRequest != null && selectedTools.isEmpty()) {
                return lightReply("当前模型或家庭连接不支持本次灯控工具，未执行。请检查连接或切换支持工具调用的模型。")
            }
            val orchestrator = SmartHomeAgentOrchestrator(
                gateway = client,
                executor = AgentToolExecutor { proposal, approvedId ->
                    executeChatToolWithVerification(proposal, prompt, approvedId, lightTurn)
                },
                config = AgentConfig(
                    maxRounds = if (isLocal) 5 else 6,
                    maxToolCalls = 8,
                    singleToolTimeoutMs = if (lightRequest is ModelLightTurn.Batch) 45_000L else 20_000L,
                    overallTimeoutMs = if (isLocal) 180_000L else 120_000L,
                    isLocalModel = isLocal,
                ),
                writeToolPredicate = { LlmDeviceControlPolicy.isDeviceWriteTool(it) },
            )

            var currentRound = 0
            val result = orchestrator.run(
                modelName = modelName,
                messages = historyMessages,
                selectedTools = selectedTools,
                approvedConfirmationId = approvedConfirmationId,
                onRoundStarting = { round, _ ->
                    currentRound = round
                    removeBlankBubble(currentBubbleId)
                    if (isLocal && round == 1) {
                        mutable.update {
                            it.copy(
                                assistantHint = "本地推理中（$modelLabel，工具 ${selectedTools.size} 个）…",
                            )
                        }
                    }
                    if (!forVoice) {
                        currentBubbleId = appendChat(V3ChatRole.Assistant, "", streaming = true)
                    }
                },
                onTextDelta = { round, fullText ->
                    if (!forVoice && round == currentRound && currentBubbleId > 0L) {
                        updateChat(currentBubbleId, fullText, streaming = true)
                    }
                    mutable.update { it.copy(assistantText = fullText) }
                },
                onToolExecuting = { toolName ->
                    if (!forVoice) {
                        removeBlankBubble(currentBubbleId)
                        currentBubbleId = -1L
                    }
                    activeToolStatusMutable.value = "[$modelLabel] 正在执行 $toolName…"
                },
            )
            activeToolStatusMutable.value = null
            if (lightRequest != null) onLightReply?.invoke()
            lastAgentTracesMutable.value = result.traces
            android.util.Log.i("AqaraPerformance", result.performanceDiagnosticLine())

            val displayReply = if (isHybridFallback && result.reply.isNotBlank()) {
                "${result.reply}\n\n（由混合模式授权云端回退：$modelLabel）"
            } else {
                result.reply
            }

            if (!forVoice) {
                if (displayReply.isNotBlank() && result.status != AgentExecutionStatus.NEEDS_CONFIRMATION) {
                    if (currentBubbleId > 0L) {
                        updateChat(currentBubbleId, displayReply, streaming = false)
                    } else {
                        appendChat(V3ChatRole.Assistant, displayReply, streaming = false)
                    }
                } else if (currentBubbleId > 0L) {
                    chatMutable.update { list -> list.filterNot { it.id == currentBubbleId } }
                }
            }

            if (result.status == AgentExecutionStatus.NEEDS_CONFIRMATION && result.pendingConfirmation != null) {
                pendingToolConfirmationMutable.value = result.pendingConfirmation
                if (!forVoice) {
                    appendChat(V3ChatRole.Tool, "⚠ 高风险操作需确认：${result.pendingConfirmation!!.summary}")
                }
                return displayReply
            }

            if (result.credentialVerified && activeCloudProfileUsed != null) {
                mutable.update {
                    val statuses = it.textModelStatusById.toMutableMap()
                    statuses[activeCloudProfileUsed.id] = V3CredentialStatus.Verified
                    it.copy(textModelStatusById = statuses)
                }
            }
            return displayReply
        } catch (e: CancellationException) {
            activeToolStatusMutable.value = null
            if (client.capabilities.isLocal) localModelManager.cancelActiveInference()
            if (!forVoice && currentBubbleId > 0L) {
                chatMutable.update { list ->
                    list.mapNotNull { item ->
                        if (item.id != currentBubbleId) item
                        else if (item.text.isBlank()) null
                        else item.copy(streaming = false)
                    }
                }
            }
            throw e
        } catch (e: LlmException) {
            activeToolStatusMutable.value = null
            if (client.capabilities.isLocal) {
                val msg = when (e.failure) {
                    com.aqaraassistant.llm.LlmFailure.MODEL_NOT_READY -> "本地 MiniCPM 模型未就绪，请先在设置中加载。"
                    com.aqaraassistant.llm.LlmFailure.CONTEXT_EXCEEDED -> "输入内容超出端侧模型上下文长度，请缩短指令后重试。"
                    com.aqaraassistant.llm.LlmFailure.TIMEOUT -> "端侧推理超时，已安全中止。"
                    else -> "端侧 MiniCPM 本地推理失败，请尝试重新加载模型或切换云端模式。"
                }
                if (!forVoice && currentBubbleId > 0L) {
                    updateChat(currentBubbleId, msg, streaming = false)
                }
                return msg
            }
            if (forVoice) {
                throw when (e.httpStatus) {
                    401, 403 -> VoiceResolutionException(VoiceResolutionFailure.LLM_AUTH, cause = e)
                    429 -> VoiceResolutionException(VoiceResolutionFailure.LLM_RATE_LIMIT, cause = e)
                    else -> VoiceResolutionException(VoiceResolutionFailure.LLM_ERROR, cause = e)
                }
            }
            val msg = when (e.httpStatus) {
                401, 403 -> "$modelLabel 未接受这枚 Key，请检查本机配置。"
                402 -> "$modelLabel 提示额度不足。"
                429 -> "$modelLabel 请求受限，请稍后重试。"
                else -> "模型回复未完成，请检查连接和模型名称后重试。"
            }
            if (currentBubbleId > 0L) {
                updateChat(currentBubbleId, msg, streaming = false)
            }
            return msg
        } catch (_: Exception) {
            activeToolStatusMutable.value = null
            if (forVoice) throw VoiceResolutionException(VoiceResolutionFailure.LLM_ERROR)
            val msg = "模型回复未完成，请检查网络或模型状态后重试。"
            if (currentBubbleId > 0L) {
                updateChat(currentBubbleId, msg, streaming = false)
            }
            return msg
        } finally {
            activeToolStatusMutable.value = null
            owned?.close()
        }
    }

    // --- Universal Device Tap: Toggle switchable devices OR immediately refresh sensor/device status ---
    fun tapDeviceCard(key: String) {
        if (!foreground || aqaraChange?.isActive == true || refresh?.isActive == true) return
        val binding = deviceBindings[key] ?: return
        if (key in busyKeys) return
        busyKeys += key
        rebuildHomeFromSnapshot()
        viewModelScope.launch {
            try {
                val existing = deviceStatusesByKey[key]
                val canSwitch = binding.switchable || existing?.power != null
                if (canSwitch) {
                    val currentPower = existing?.power
                    if (currentPower != null) {
                        val desired = currentPower.opposite
                        applyOptimisticPower(binding.key, desired)
                        directSetDevicePower(binding, desired)
                    } else {
                        val freshPower = fetchSingleDeviceStatus(binding)?.power
                        if (freshPower != null) {
                            val desired = freshPower.opposite
                            applyOptimisticPower(binding.key, desired)
                            directSetDevicePower(binding, desired)
                        }
                    }
                } else {
                    fetchSingleDeviceStatus(binding)
                }
            } finally {
                busyKeys -= key
                rebuildHomeFromSnapshot()
            }
        }
    }

    private suspend fun resolveEndpointId(controller: AqaraDeviceController, binding: DeviceBinding): String? {
        endpointIdByKey[binding.key]?.let { return it }
        val discovered = controller.discoverAll() ?: return null
        if (deviceBindings[binding.key] != binding) return null
        val byId = discovered.filter { it.matchesCatalogId(binding.catalogId) }
        val matched = if (byId.isNotEmpty()) byId.singleOrNull() ?: return null
            else discovered.singleOrNull {
                it.deviceName == binding.deviceName && it.endpointName == binding.endpointName &&
                    (binding.roomName.isEmpty() || it.roomName == binding.roomName)
            } ?: return null
        endpointIdByKey[binding.key] = matched.id
        return matched.id
    }

    private suspend fun fetchSingleDeviceStatus(binding: DeviceBinding): AqaraDeviceStatus? {
        val stored = withContext(Dispatchers.IO) { secrets.load("aqara") }
        if (stored !is ProviderSecretStore.ReadResult.Available) return null
        val credentials = McpCredentialProvider { id -> if (id == AqaraMcp.serverId) stored.value else null }
        val controller = AqaraDeviceController(SdkMcpSessionFactory(receiveServerEvents = false), credentials)
        return try {
            val epId = resolveEndpointId(controller, binding) ?: return null
            controller.readStatus(epId)?.also { st ->
                deviceStatusesByKey[binding.key] = st
                rebuildHomeFromSnapshot()
            }
        } catch (c: CancellationException) {
            throw c
        } catch (_: Exception) {
            null
        } finally {
            withContext(NonCancellable) { controller.close() }
        }
    }

    private fun applyOptimisticPower(key: String, desired: AqaraPower) {
        val merged = DevicePowerStateMerge.optimisticStatus(deviceStatusesByKey[key], desired)
        deviceStatusesByKey[key] = merged
        pendingPowerWriteByKey[key] = desired to (System.currentTimeMillis() + 8_000L)
        rebuildHomeFromSnapshot()
    }

    private fun clearPendingPower(key: String, confirmed: AqaraPower? = null) {
        val pending = pendingPowerWriteByKey[key]
        if (confirmed != null && pending?.first == confirmed) {
            pendingPowerWriteByKey.remove(key)
        } else if (pending != null && System.currentTimeMillis() > pending.second) {
            pendingPowerWriteByKey.remove(key)
        }
    }

    private suspend fun directSetDevicePower(binding: DeviceBinding, desired: AqaraPower): String {
        val stored = withContext(Dispatchers.IO) { secrets.load("aqara") }
        if (stored !is ProviderSecretStore.ReadResult.Available) return "未配置 Aqara Token"
        val credentials = McpCredentialProvider { id -> if (id == AqaraMcp.serverId) stored.value else null }
        val controller = AqaraDeviceController(SdkMcpSessionFactory(receiveServerEvents = false), credentials)
        var attempt = LocalExecutionAttempt.PRE_DISPATCH
        try {
            val epId = resolveEndpointId(controller, binding) ?: return "未匹配到设备端点"
            attempt = LocalExecutionAttempt.DELIVERY_UNKNOWN
            val verified = controller.setPowerVerified(epId, desired)
            val updated = verified.actualStatus
            return when (verified.outcome) {
                DeviceVerifyOutcome.VERIFIED -> {
                    attempt = LocalExecutionAttempt.READBACK_VERIFIED
                    if (updated != null) {
                        val displayed = deviceStatusesByKey[binding.key]
                        val merged = DevicePowerStateMerge.mergeAfterCommand(displayed, updated, desired)
                        deviceStatusesByKey[binding.key] = merged
                        if (merged.power == desired) clearPendingPower(binding.key, desired)
                        rebuildHomeFromSnapshot()
                    }
                    if (prefs.proactiveIntelligencePrefs().enabled) {
                        com.aqaraassistant.app.proactive.ProactiveOperationLogger.logDeviceControl(
                            getApplication(),
                            AiSceneAction(
                                deviceQuery = binding.deviceName,
                                roomName = binding.roomName,
                                power = if (desired == AqaraPower.ON) "on" else "off",
                            ),
                        )
                    }
                    if (desired == AqaraPower.ON) "已开启" else "已关闭"
                }
                DeviceVerifyOutcome.SUBMITTED_UNCONFIRMED -> {
                    if (updated != null) {
                        val displayed = deviceStatusesByKey[binding.key]
                        deviceStatusesByKey[binding.key] = DevicePowerStateMerge.mergeAfterCommand(
                            displayed,
                            updated,
                            desired,
                        )
                        rebuildHomeFromSnapshot()
                    }
                    verified.message
                }
                DeviceVerifyOutcome.STATE_MISMATCH, DeviceVerifyOutcome.FAILED -> {
                    if (updated != null) {
                        val displayed = deviceStatusesByKey[binding.key]
                        deviceStatusesByKey[binding.key] = DevicePowerStateMerge.mergeAfterCommand(
                            displayed,
                            updated,
                            pendingPowerWriteByKey[binding.key]?.first ?: desired,
                        )
                        rebuildHomeFromSnapshot()
                    }
                    verified.message
                }
            }
        } catch (c: CancellationException) {
            throw c
        } catch (_: Exception) {
            return "控制设备时发生网络异常"
        } finally {
            historyMutable.update { it.recordManualDeviceControl(attempt) }
            withContext(NonCancellable) { controller.close() }
        }
    }

    private suspend fun directSetDeviceBrightness(binding: DeviceBinding, percent: Int): Boolean {
        val stored = withContext(Dispatchers.IO) { secrets.load("aqara") }
        if (stored !is ProviderSecretStore.ReadResult.Available) return false
        val credentials = McpCredentialProvider { id -> if (id == AqaraMcp.serverId) stored.value else null }
        val controller = AqaraDeviceController(SdkMcpSessionFactory(receiveServerEvents = false), credentials)
        return try {
            val epId = resolveEndpointId(controller, binding) ?: return false
            val ok = controller.setBrightnessVerified(epId, percent).outcome == DeviceVerifyOutcome.VERIFIED
            if (ok) {
                val clamped = percent.coerceIn(1, 100)
                val prev = deviceStatusesByKey[binding.key]
                deviceStatusesByKey[binding.key] = (prev ?: AqaraDeviceStatus(summary = "已开启")).copy(
                    power = AqaraPower.ON,
                    brightnessPercent = clamped,
                    summary = "已开启 · $clamped%",
                )
                rebuildHomeFromSnapshot()
            }
            ok
        } catch (c: CancellationException) {
            throw c
        } catch (_: Exception) {
            false
        } finally {
            withContext(NonCancellable) { controller.close() }
        }
    }

    private suspend fun directSetDeviceColorTemp(binding: DeviceBinding, kelvin: Int): Boolean {
        val stored = withContext(Dispatchers.IO) { secrets.load("aqara") }
        if (stored !is ProviderSecretStore.ReadResult.Available) return false
        val credentials = McpCredentialProvider { id -> if (id == AqaraMcp.serverId) stored.value else null }
        val controller = AqaraDeviceController(SdkMcpSessionFactory(receiveServerEvents = false), credentials)
        return try {
            val epId = resolveEndpointId(controller, binding) ?: return false
            val ok = controller.setColorTemperatureVerified(epId, kelvin).outcome == DeviceVerifyOutcome.VERIFIED
            if (ok) {
                val clamped = kelvin.coerceIn(2700, 6500)
                val prev = deviceStatusesByKey[binding.key]
                deviceStatusesByKey[binding.key] = (prev ?: AqaraDeviceStatus(summary = "已开启")).copy(
                    colorTempKelvin = clamped,
                    summary = prev?.summary ?: "已开启 · ${clamped}K",
                )
                rebuildHomeFromSnapshot()
            }
            ok
        } catch (c: CancellationException) {
            throw c
        } catch (_: Exception) {
            false
        } finally {
            withContext(NonCancellable) { controller.close() }
        }
    }

    private suspend fun directSetDeviceColor(binding: DeviceBinding, colorValue: String, fallbackName: String? = null): Boolean {
        val stored = withContext(Dispatchers.IO) { secrets.load("aqara") }
        if (stored !is ProviderSecretStore.ReadResult.Available) return false
        val credentials = McpCredentialProvider { id -> if (id == AqaraMcp.serverId) stored.value else null }
        val controller = AqaraDeviceController(SdkMcpSessionFactory(receiveServerEvents = false), credentials)
        return try {
            val epId = resolveEndpointId(controller, binding) ?: return false
            val ok = controller.setColor(epId, colorValue, fallbackName)
            if (ok) {
                val prev = deviceStatusesByKey[binding.key]
                deviceStatusesByKey[binding.key] = (prev ?: AqaraDeviceStatus(summary = "已开启")).copy(
                    power = AqaraPower.ON,
                    colorValue = colorValue,
                    summary = "已开启 · 彩光",
                )
                rebuildHomeFromSnapshot()
            }
            ok
        } catch (c: CancellationException) {
            throw c
        } catch (_: Exception) {
            false
        } finally {
            withContext(NonCancellable) { controller.close() }
        }
    }

    fun clearLight() {
        lightMutable.value = null
        lightJob?.cancel()
        lightJob = null
        writeJob?.cancel()
    }

    fun openLight(key: String) {
        if (!foreground || aqaraChange?.isActive == true || refresh?.isActive == true) return
        clearLight()
        val binding = deviceBindings[key] ?: return
        val cached = deviceStatusesByKey[key]
        lightMutable.value = V3LightPowerUi(
            key = key,
            busy = true,
            power = cached?.power,
            brightnessPercent = cached?.brightnessPercent,
            colorTempKelvin = cached?.colorTempKelvin,
            hint = "正在读取实时亮度与色温…",
        )
        lightJob = viewModelScope.launch {
            val fresh = fetchSingleDeviceStatus(binding)
            ensureActive()
            if (fresh != null) {
                lightMutable.value = V3LightPowerUi(
                    key = key,
                    power = fresh.power,
                    brightnessPercent = fresh.brightnessPercent,
                    colorTempKelvin = fresh.colorTempKelvin,
                    ready = true,
                )
            } else {
                lightMutable.value = V3LightPowerUi(key, ready = true, hint = "暂未读到最新状态，仍可直接尝试调节。")
            }
        }
    }

    fun toggleOpenedLightPower(key: String) {
        val binding = deviceBindings[key] ?: return
        val ui = lightMutable.value ?: return
        if (!foreground || ui.key != key || ui.busy) return
        val desired = (ui.power ?: AqaraPower.OFF).opposite
        lightMutable.value = ui.copy(busy = true, hint = "正在${desired.action}…")
        writeJob = viewModelScope.launch {
            val msg = directSetDevicePower(binding, desired)
            val latest = deviceStatusesByKey[key]
            lightMutable.value = ui.copy(
                busy = false,
                power = latest?.power ?: desired,
                brightnessPercent = latest?.brightnessPercent ?: ui.brightnessPercent,
                colorTempKelvin = latest?.colorTempKelvin ?: ui.colorTempKelvin,
                ready = true,
                hint = msg,
            )
        }
    }

    fun setOpenedLightBrightness(key: String, percent: Int) {
        val binding = deviceBindings[key] ?: return
        val ui = lightMutable.value ?: return
        if (!foreground || ui.key != key || ui.busy) return
        lightMutable.value = ui.copy(busy = true, hint = "正在调节亮度至 $percent%…")
        writeJob = viewModelScope.launch {
            val ok = directSetDeviceBrightness(binding, percent)
            lightMutable.value = ui.copy(
                busy = false,
                power = if (ok) AqaraPower.ON else ui.power,
                brightnessPercent = if (ok) percent else ui.brightnessPercent,
                hint = if (ok) "亮度已调至 $percent%" else "该灯具不支持亮度调节或调节失败。",
            )
        }
    }

    fun setOpenedLightColorTemp(key: String, kelvin: Int) {
        val binding = deviceBindings[key] ?: return
        val ui = lightMutable.value ?: return
        if (!foreground || ui.key != key || ui.busy) return
        lightMutable.value = ui.copy(busy = true, hint = "正在调节色温至 ${kelvin}K…")
        writeJob = viewModelScope.launch {
            val ok = directSetDeviceColorTemp(binding, kelvin)
            lightMutable.value = ui.copy(
                busy = false,
                colorTempKelvin = if (ok) kelvin else ui.colorTempKelvin,
                hint = if (ok) "色温已调至 ${kelvin}K" else "该灯具不支持色温调节或调节失败。",
            )
        }
    }

    fun setOpenedLightColor(key: String, hex: String, colorName: String) {
        val binding = deviceBindings[key] ?: return
        val ui = lightMutable.value ?: return
        if (!foreground || ui.key != key || ui.busy) return
        lightMutable.value = ui.copy(busy = true, hint = "正在切换颜色…")
        writeJob = viewModelScope.launch {
            val ok = directSetDeviceColor(binding, hex, fallbackName = colorName)
            lightMutable.value = ui.copy(
                busy = false,
                power = if (ok) AqaraPower.ON else ui.power,
                hint = if (ok) "颜色已切换" else "该灯具不支持颜色调节或切换失败。",
            )
        }
    }

    // --- Device Block Customization (Rename, Hide / Unhide, Drag Reorder) ---
    fun reorderDevices(orderedVisibleStableIds: List<String>) {
        if (orderedVisibleStableIds.isEmpty()) return
        val existing = prefs.deviceOrder().toMutableList()
        val subset = orderedVisibleStableIds.toSet()
        val merged = mutableListOf<String>()
        var inserted = false
        for (id in existing) {
            if (id in subset) {
                if (!inserted) {
                    merged.addAll(orderedVisibleStableIds)
                    inserted = true
                }
            } else {
                merged.add(id)
            }
        }
        if (!inserted) merged.addAll(orderedVisibleStableIds)
        prefs.setDeviceOrder(merged)
        rebuildHomeFromSnapshot()
    }

    fun renameDevice(stableId: String, customName: String?) {
        prefs.setCustomName(stableId, customName)
        rebuildHomeFromSnapshot()
    }

    fun hideDevice(stableId: String, displayName: String) {
        prefs.setHidden(stableId, displayName, hidden = true)
        mutable.update { it.copy(hiddenDevices = prefs.hiddenDevices()) }
        rebuildHomeFromSnapshot()
    }

    fun unhideDevice(stableId: String) {
        prefs.setHidden(stableId, "", hidden = false)
        mutable.update { it.copy(hiddenDevices = prefs.hiddenDevices()) }
        rebuildHomeFromSnapshot()
    }

    fun runAiScene(scene: AiCustomScene) {
        aiSceneFeedbackMutable.value = "正在执行「${scene.name}」…"
        viewModelScope.launch {
            val res = executeAiActions(scene.actions)
            aiSceneFeedbackMutable.value = "✓ 「${scene.name}」：$res"
        }
    }

    fun deleteAiScene(id: String) {
        aiScenesMutable.value = aiStore.deleteScene(id)
    }

    fun toggleAutomation(id: String, enabled: Boolean) {
        aiAutomationsMutable.value = aiStore.toggleAutomation(id, enabled)
    }

    fun runAutomationNow(rule: AiAutomationRule) {
        aiSceneFeedbackMutable.value = "正在执行自动化「${rule.name}」…"
        viewModelScope.launch {
            rule.wakeUpMessage?.takeIf { it.isNotBlank() }?.let { speakTextReplyIfEnabled(it) }
            val res = executeAiActions(rule.actions)
            aiSceneFeedbackMutable.value = "⏰ 「${rule.name}」：$res"
        }
    }

    fun deleteAutomation(id: String) {
        aiAutomationsMutable.value = aiStore.deleteAutomation(id)
    }

    fun toggleLocalAutomation(id: String, enabled: Boolean) {
        localAutomationsMutable.value = localAutomationStore.toggle(id, enabled)
        AutomationBootstrap.sync(getApplication())
    }

    fun deleteLocalAutomation(id: String) {
        localAutomationsMutable.value = localAutomationStore.delete(id)
        AutomationBootstrap.sync(getApplication())
    }

    fun dismissPhoneAutoDraft() { phoneAutoDraftMutable.value = null }
    fun dismissSensorAutoDraft() { sensorAutoDraftMutable.value = null }
    fun dismissAiSceneDraft() { aiSceneDraftMutable.value = null }

    fun confirmPhoneAutoDraft() = confirmLocalAutoDraft(phoneAutoDraftMutable)
    fun confirmSensorAutoDraft() = confirmLocalAutoDraft(sensorAutoDraftMutable)

    private fun confirmLocalAutoDraft(holder: MutableStateFlow<AutomationAiDraft?>) {
        val draft = holder.value?.rule ?: return
        localAutomationsMutable.value = localAutomationStore.upsert(draft)
        holder.value = null
        AutomationBootstrap.sync(getApplication())
    }

    fun confirmAiSceneDraft() {
        val scene = aiSceneDraftMutable.value?.scene ?: return
        aiScenesMutable.value = aiStore.upsertScene(scene)
        aiSceneDraftMutable.value = null
    }

    fun runLocalAutomationNow(rule: LocalAutomationRule) {
        viewModelScope.launch {
            val res = executeLocalAutomationRule(rule)
            aiSceneFeedbackMutable.value = "⚙ 「${rule.name}」：$res"
        }
    }

    fun generatePhoneAutomationFromText(text: String) = generateAutomationFromText(
        text,
        setOf(
            AutomationTriggerKind.TIME,
            AutomationTriggerKind.BLUETOOTH,
            AutomationTriggerKind.WIFI,
            AutomationTriggerKind.GEOFENCE,
        ),
        phoneAutoDraftMutable,
        phoneAutoBusyMutable,
    )

    fun generateSensorAutomationFromText(text: String) = generateAutomationFromText(
        text,
        setOf(AutomationTriggerKind.AQARA_SENSOR),
        sensorAutoDraftMutable,
        sensorAutoBusyMutable,
    )

    fun openManualPhoneAutomationEditor() {
        automationEditorIsEditMutable.value = false
        automationEditorDraftMutable.value = com.aqaraassistant.app.automation.AutomationEditorDraft.emptyPhone()
    }

    fun openManualSensorAutomationEditor() {
        automationEditorIsEditMutable.value = false
        automationEditorDraftMutable.value = com.aqaraassistant.app.automation.AutomationEditorDraft().apply {
            triggers.add(
                ManualAutomationForm.ConditionLine(type = ManualAutomationForm.ConditionType.AQARA_SENSOR),
            )
            actions.add(ManualAutomationForm.ActionLine(type = ManualAutomationForm.ActionType.DEVICE))
        }
    }

    fun editLocalAutomation(rule: LocalAutomationRule) {
        automationEditorIsEditMutable.value = true
        automationEditorDraftMutable.value = com.aqaraassistant.app.automation.AutomationEditorDraft.fromRule(rule)
    }

    fun dismissAutomationEditor() {
        automationEditorDraftMutable.value = null
    }

    fun saveAutomationEditorDraft(draft: com.aqaraassistant.app.automation.AutomationEditorDraft) {
        val built = ManualAutomationForm.build(draft.toFormInput()).getOrElse { error ->
            aiSceneFeedbackMutable.value = error.message ?: "保存失败"
            return
        }
        val prev = localAutomationStore.rules().firstOrNull { it.id == built.id }
        val toSave = built.copy(
            enabled = draft.enabled,
            executeOnce = draft.executeOnce,
            lastTriggeredAtMs = prev?.lastTriggeredAtMs,
            lastSensorSnapshot = prev?.lastSensorSnapshot,
        )
        localAutomationsMutable.value = localAutomationStore.upsert(toSave)
        automationEditorDraftMutable.value = null
        AutomationBootstrap.sync(getApplication())
        aiSceneFeedbackMutable.value = "已保存自动化「${toSave.name}」"
    }

    fun trialAutomationEditorDraft(draft: com.aqaraassistant.app.automation.AutomationEditorDraft) {
        viewModelScope.launch {
            val rule = ManualAutomationForm.build(draft.toFormInput()).getOrNull() ?: return@launch
            val steps = executeLocalAutomationSteps(rule, markTriggered = false)
            aiSceneFeedbackMutable.value = buildString {
                append("试跑「${rule.name}」\n")
                steps.forEach { s ->
                    append("${s.index}. ${s.label}：${s.detail}\n")
                }
            }.trim()
        }
    }

    fun defaultGeofenceCoordinates(): Pair<Double, Double>? = prefs.cachedHomeCoordinates()

    fun automationSceneCatalog(): List<AutomationSceneOption> =
        syncedScenes.mapIndexed { idx, scene -> AutomationSceneOption("scene-$idx", scene.name) }

    internal fun deviceResolveHintsForEditor(): List<DeviceResolveHint> = deviceResolveHints()

    fun updateAutomationEditorDraft(draft: com.aqaraassistant.app.automation.AutomationEditorDraft) {
        automationEditorDraftMutable.value = draft
    }

    fun requestEditorCurrentLocation(onResult: (Double, Double) -> Unit) {
        viewModelScope.launch {
            val coords = withContext(Dispatchers.IO) { homeLocationResolver.currentCoordinates() }
            if (coords != null) {
                onResult(coords.first, coords.second)
            } else {
                aiSceneFeedbackMutable.value = "无法获取当前位置，请检查定位权限"
            }
        }
    }

    fun generateAiSceneFromText(text: String) {
        if (text.isBlank() || aiSceneBusyMutable.value) return
        aiSceneBusyMutable.value = true
        viewModelScope.launch {
            try {
                val deviceLines = deviceResolveHints().map { "${it.displayName} room=${it.roomName}" }
                val system = AiSceneAiCodegen.systemPrompt(deviceLines)
                val profile = activeTextProfile() ?: run {
                    aiSceneDraftMutable.value = AiSceneDraft(null, emptyList(), "未配置文字模型")
                    return@launch
                }
                val stored = withContext(Dispatchers.IO) { secrets.load(profile.secretStorageKey()) }
                val secret = (stored as? ProviderSecretStore.ReadResult.Available)?.value
                if (secret == null) {
                    aiSceneDraftMutable.value = AiSceneDraft(null, emptyList(), "文字模型凭据不可用")
                    return@launch
                }
                val client = openTextModelGateway(profile) { secret }
                val reply = StringBuilder()
                client.stream(
                    LlmRequest(
                        model = profile.model,
                        messages = listOf(LlmMessage.System(system), LlmMessage.User(text)),
                        tools = emptyList(),
                    ),
                ).collect { ev ->
                    if (ev is LlmEvent.TextDelta) reply.append(ev.text)
                }
                aiSceneDraftMutable.value = AiSceneAiCodegen.parseLlmJson(reply.toString())
            } catch (_: Exception) {
                aiSceneDraftMutable.value = AiSceneDraft(null, emptyList(), "AI 生成失败")
            } finally {
                aiSceneBusyMutable.value = false
            }
        }
    }

    private fun generateAutomationFromText(
        text: String,
        allowedTriggers: Set<AutomationTriggerKind>,
        draftHolder: MutableStateFlow<AutomationAiDraft?>,
        busy: MutableStateFlow<Boolean>,
    ) {
        if (text.isBlank() || busy.value) return
        busy.value = true
        viewModelScope.launch {
            try {
                val hints = deviceResolveHints()
                if (syncedScenes.isEmpty()) {
                    try { loadScenesInternal() } catch (_: Exception) {}
                }
                val scenes = syncedScenes
                val system = AutomationAiCodegen.systemPrompt(hints, scenes, allowedTriggers)
                val profile = activeTextProfile() ?: run {
                    draftHolder.value = AutomationAiDraft(null, emptyList(), "未配置文字模型")
                    return@launch
                }
                val stored = withContext(Dispatchers.IO) { secrets.load(profile.secretStorageKey()) }
                val secret = (stored as? ProviderSecretStore.ReadResult.Available)?.value
                if (secret == null) {
                    draftHolder.value = AutomationAiDraft(null, emptyList(), "文字模型凭据不可用")
                    return@launch
                }
                val client = openTextModelGateway(profile) { secret }
                val reply = StringBuilder()
                client.stream(
                    LlmRequest(
                        model = profile.model,
                        messages = listOf(LlmMessage.System(system), LlmMessage.User(text)),
                        tools = emptyList(),
                    ),
                ).collect { ev ->
                    if (ev is LlmEvent.TextDelta) reply.append(ev.text)
                }
                var draft = AutomationAiCodegen.parseLlmJson(reply.toString())
                val rule = draft.rule
                if (rule != null && rule.trigger.kind !in allowedTriggers) {
                    draft = AutomationAiDraft(null, draft.warnings, "触发类型不在本区域允许范围")
                }
                draft.rule?.let { r ->
                    val resolved = resolveAutomationReferences(r, hints, scenes)
                    draft = draft.copy(rule = resolved.first, warnings = draft.warnings + resolved.second)
                }
                draftHolder.value = draft
            } catch (_: Exception) {
                draftHolder.value = AutomationAiDraft(null, emptyList(), "AI 生成失败，请重试")
            } finally {
                busy.value = false
            }
        }
    }

    private fun deviceResolveHints(): List<DeviceResolveHint> =
        deviceBindings.values.mapNotNull { b ->
            val endpointId = endpointIdByKey[b.key] ?: return@mapNotNull null
            DeviceResolveHint(
                endpointId = endpointId,
                displayName = prefs.customNames()[b.stableId] ?: defaultCardName(b.endpointName, b.deviceName),
                roomName = b.roomName,
                deviceType = b.deviceType,
            )
        }

    private fun resolveAutomationReferences(
        rule: LocalAutomationRule,
        hints: List<DeviceResolveHint>,
        scenes: List<AqaraCatalogScene>,
    ): Pair<LocalAutomationRule, List<String>> {
        val warnings = mutableListOf<String>()
        var trigger = rule.trigger
        val sensor = trigger.sensor
        if (sensor != null && sensor.endpointId.isBlank()) {
            val id = AutomationAiCodegen.resolveDeviceEndpoint(hints, sensor.deviceName, null)
            if (id == null) warnings += "未匹配传感器：${sensor.deviceName}"
            else trigger = trigger.copy(sensor = sensor.copy(endpointId = id))
        }
        val actions = rule.actions.map { action ->
            if (action.kind == AutomationActionKind.RUN_SCENE && action.sceneId.isNullOrBlank()) {
                val name = action.sceneName.orEmpty()
                val sid = AutomationAiCodegen.resolveSceneId(scenes, name)
                if (sid == null) warnings += "未匹配场景：$name"
                action.copy(sceneId = sid)
            } else action
        }
        return rule.copy(trigger = trigger, actions = actions) to warnings
    }

    data class AutomationStepResult(val index: Int, val label: String, val detail: String)

    private suspend fun executeLocalAutomationSteps(
        rule: LocalAutomationRule,
        markTriggered: Boolean = true,
    ): List<AutomationStepResult> {
        val steps = mutableListOf<AutomationStepResult>()
        var stepIndex = 1
        for (action in rule.actions) {
            when (action.kind) {
                AutomationActionKind.DEVICE_CONTROL -> {
                    val dev = action.device ?: continue
                    val res = executeAiActions(listOf(dev.toAiSceneAction()))
                    steps += AutomationStepResult(stepIndex++, "设备控制", res)
                }
                AutomationActionKind.RUN_SCENE -> {
                    val sceneId = action.sceneId
                    val scene = if (!sceneId.isNullOrBlank()) {
                        sceneById[sceneId]
                    } else {
                        syncedScenes.firstOrNull { it.name.equals(action.sceneName, true) }
                    }
                    val detail = if (scene == null) {
                        "未找到场景"
                    } else if (runSceneInternal(scene)) {
                        "已执行场景「${scene.name}」"
                    } else {
                        "场景执行失败"
                    }
                    steps += AutomationStepResult(stepIndex++, "执行场景", detail)
                }
                AutomationActionKind.SPEAK -> {
                    val msg = action.speakText.orEmpty()
                    if (msg.isNotBlank()) speakTextReplyIfEnabled(msg)
                    steps += AutomationStepResult(stepIndex++, "TTS 播报", if (msg.isBlank()) "内容为空" else "已播报")
                }
                AutomationActionKind.NOTIFY -> {
                    AutomationNotificationHelper.showActionNotification(
                        getApplication(),
                        action.notifyTitle.orEmpty().ifBlank { rule.name },
                        action.notifyBody.orEmpty().ifBlank { rule.name },
                    )
                    steps += AutomationStepResult(stepIndex++, "系统通知", "已发送")
                }
                AutomationActionKind.DELAY -> {
                    val ms = (action.delayMinutes.coerceAtLeast(0) * 60L + action.delaySeconds.coerceAtLeast(0)) * 1000L
                    if (ms > 0) kotlinx.coroutines.delay(ms)
                    steps += AutomationStepResult(
                        stepIndex++,
                        "延时",
                        "${action.delayMinutes} 分 ${action.delaySeconds} 秒",
                    )
                }
            }
        }
        if (markTriggered) {
            localAutomationStore.markTriggered(rule.id, System.currentTimeMillis())
        }
        return steps
    }

    private suspend fun executeLocalAutomationRule(
        rule: LocalAutomationRule,
        applyExecuteOnce: Boolean = false,
    ): String {
        val steps = executeLocalAutomationSteps(rule, markTriggered = applyExecuteOnce)
        if (applyExecuteOnce && rule.executeOnce) {
            localAutomationsMutable.value = localAutomationStore.toggle(rule.id, false)
            AutomationBootstrap.sync(getApplication())
        }
        return steps.joinToString("；") { "${it.label}：${it.detail}" }.ifBlank { "已完成" }
    }

    fun addMemoryTriple(subject: String, relation: String, target: String, category: String, detail: String) {
        memoryTriplesMutable.value = memoryGraph.upsertTriple(subject, relation, target, category, detail)
    }

    fun updateMemoryTriple(id: String, subject: String, relation: String, target: String, category: String, detail: String) {
        memoryTriplesMutable.value = memoryGraph.updateTriple(id, subject, relation, target, category, detail)
    }

    fun deleteMemoryTriple(id: String) {
        memoryTriplesMutable.value = memoryGraph.deleteTriple(id)
    }

    fun clearMemoryGraph() {
        memoryTriplesMutable.value = memoryGraph.clearAll()
    }

    private fun refreshProactiveCards() {
        proactiveCardsMutable.value = proactiveStateStore.activeRecommendations()
            .map { it.toCard() }
    }

    fun setProactiveIntelligenceEnabled(enabled: Boolean) {
        val updated = prefs.updateProactiveIntelligencePrefs { it.copy(enabled = enabled) }
        mutable.update { it.copy(proactivePrefs = updated) }
        if (!enabled) {
            proactiveStateStore.saveActiveRecommendations(emptyList())
            refreshProactiveCards()
        }
    }

    fun clearProactiveOperationHistory() {
        operationLogStore.clearAll()
        proactiveStateStore.clearFeedback()
        proactiveStateStore.saveActiveRecommendations(emptyList())
        refreshProactiveCards()
    }

    fun ignoreProactiveRecommendation(recId: String) {
        val rec = proactiveStateStore.activeRecommendations().firstOrNull { it.id == recId } ?: return
        proactiveStateStore.recordIgnore(rec.patternKey)
        proactiveStateStore.saveActiveRecommendations(
            proactiveStateStore.activeRecommendations().filterNot { it.id == recId },
        )
        refreshProactiveCards()
        com.aqaraassistant.app.proactive.runtime.ProactiveNotificationHelper.cancel(getApplication(), recId)
    }

    fun blockProactiveRecommendation(recId: String) {
        val rec = proactiveStateStore.activeRecommendations().firstOrNull { it.id == recId } ?: return
        proactiveStateStore.blockPattern(rec.patternKey)
        proactiveStateStore.saveActiveRecommendations(
            proactiveStateStore.activeRecommendations().filterNot { it.id == recId },
        )
        refreshProactiveCards()
        com.aqaraassistant.app.proactive.runtime.ProactiveNotificationHelper.cancel(getApplication(), recId)
    }

    fun executeProactiveRecommendation(recId: String) {
        viewModelScope.launch {
            val rec = proactiveStateStore.activeRecommendations().firstOrNull { it.id == recId } ?: return@launch
            when (rec.action.kind) {
                com.aqaraassistant.app.proactive.ProactiveOperationKind.DEVICE_CONTROL -> {
                    val act = rec.action.deviceAction ?: return@launch
                    executeAiActions(listOf(act))
                }
                com.aqaraassistant.app.proactive.ProactiveOperationKind.RUN_SCENE -> {
                    val scene = syncedScenes.firstOrNull {
                        it.name.equals(rec.action.sceneName, true) ||
                            rec.action.sceneId != null && it.name == rec.action.sceneId
                    }
                    if (scene != null) runSceneInternal(scene)
                }
                com.aqaraassistant.app.proactive.ProactiveOperationKind.VOICE_DIAGNOSTIC -> return@launch
            }
            ignoreProactiveRecommendation(recId)
        }
    }

    fun convertProactiveToAutomation(recId: String) {
        val rec = proactiveStateStore.activeRecommendations().firstOrNull { it.id == recId } ?: return
        val timeTrigger = AutomationTimeTrigger(
            hour = rec.typicalHour,
            minute = rec.typicalMinute,
            weekdays = rec.weekdays,
        )
        val actions = when (rec.action.kind) {
            com.aqaraassistant.app.proactive.ProactiveOperationKind.DEVICE_CONTROL -> {
                val dev = rec.action.deviceAction ?: return
                listOf(
                    AutomationAction(
                        kind = AutomationActionKind.DEVICE_CONTROL,
                        device = AutomationDeviceAction(
                            deviceQuery = dev.deviceQuery,
                            roomName = dev.roomName,
                            power = dev.power,
                            brightness = dev.brightness,
                            colorTempKelvin = dev.colorTempKelvin,
                            color = dev.color,
                        ),
                    ),
                )
            }
            com.aqaraassistant.app.proactive.ProactiveOperationKind.RUN_SCENE -> listOf(
                AutomationAction(
                    kind = AutomationActionKind.RUN_SCENE,
                    sceneId = rec.action.sceneId,
                    sceneName = rec.action.sceneName,
                ),
            )
            com.aqaraassistant.app.proactive.ProactiveOperationKind.VOICE_DIAGNOSTIC -> return
        }
        val rule = LocalAutomationRule(
            name = "主动智能：${rec.title.take(24)}",
            trigger = AutomationTrigger(kind = AutomationTriggerKind.TIME, time = timeTrigger),
            actions = actions,
        )
        val merged = localAutomationStore.rules() + rule
        localAutomationStore.saveRules(merged)
        localAutomationsMutable.value = merged
        com.aqaraassistant.app.automation.runtime.AutomationBootstrap.sync(getApplication())
        ignoreProactiveRecommendation(recId)
    }

    // --- Voice Preferences & TTS Test ---
    fun selectVoiceSpeaker(speakerId: String) {
        val updated = prefs.updateVoicePreferences { it.copy(speakerId = speakerId) }
        mutable.update { it.copy(voicePrefs = updated) }
    }

    fun setContinuousCall(enabled: Boolean) {
        val updated = prefs.updateVoicePreferences { it.copy(continuousCall = enabled) }
        mutable.update { it.copy(voicePrefs = updated) }
    }

    fun setAutoSpeak(enabled: Boolean) {
        val updated = prefs.updateVoicePreferences { it.copy(autoSpeak = enabled) }
        mutable.update { it.copy(voicePrefs = updated) }
    }

    fun setAllowInterrupt(enabled: Boolean) {
        val updated = prefs.updateVoicePreferences { it.copy(allowInterrupt = enabled) }
        mutable.update { it.copy(voicePrefs = updated) }
    }

    fun cycleListenIdleTimeoutSeconds() {
        val choices = listOf(5, 8, 10, 15, 30)
        val current = state.value.voicePrefs.listenIdleTimeoutSeconds
        val next = choices[(choices.indexOf(current).takeIf { it >= 0 } ?: 0).let { (it + 1) % choices.size }]
        val updated = prefs.updateVoicePreferences { it.copy(listenIdleTimeoutSeconds = next) }
        mutable.update { it.copy(voicePrefs = updated) }
    }

    fun setThemeMode(mode: ThemePreference) {
        val updated = prefs.updateVoicePreferences { it.copy(themeMode = mode) }
        mutable.update { it.copy(voicePrefs = updated) }
    }

    private fun speakTextReplyIfEnabled(reply: String) {
        if (!foreground || reply.isBlank()) return
        if (!state.value.voicePrefs.autoSpeak || !isCurrentTtsUsable()) return
        autoSpeakJob?.cancel()
        autoSpeakJob = viewModelScope.launch {
            var session: com.aqaraassistant.voice.PlaybackOutput.Session? = null
            try {
                session = azPlayback.open()
                dynamicTts.synthesize(reply.take(500)).collect { frame ->
                    session.enqueue(frame)
                }
                session.drain()
            } catch (c: CancellationException) {
                session?.abort()
                throw c
            } catch (_: Exception) {
                runCatching { session?.drain() }
                session?.abort()
            }
        }
    }

    fun testVoicePlayback() {
        if (!foreground || voiceTestJob?.isActive == true) return
        val isModelBest = state.value.voicePrefs.ttsProvider == VoiceTtsProvider.MODELBEST
        val label = if (isModelBest) "面壁 VoxCPM2" else "豆包"
        voiceTestJob = viewModelScope.launch {
            mutable.update { it.copy(voiceTestHint = "正在通过${label}流式合成试听…") }
            var session: com.aqaraassistant.voice.PlaybackOutput.Session? = null
            try {
                session = azPlayback.open()
                dynamicTts.synthesize("你好，${label}语音已连接，可以随时控制家里的灯光、开关和场景。").collect { frame ->
                    session.enqueue(frame)
                }
                session.drain()
                mutable.update { it.copy(voiceTestHint = "✓ ${label}语音播报测试成功。") }
            } catch (c: CancellationException) {
                session?.abort()
                throw c
            } catch (e: Exception) {
                runCatching { session?.drain() }
                session?.abort()
                val detail = e.message?.take(60)?.takeIf { it.isNotBlank() }?.let { "（$it）" }.orEmpty()
                mutable.update { it.copy(voiceTestHint = "${label}播报测试失败，请检查 API Key 或网络$detail。") }
            }
        }
    }

    private companion object {
        const val VOICE_STT = "doubao-stt"
        const val VOICE_TTS = "doubao-tts"
        const val VOICE_MODELBEST = "modelbest-voice"
    }

    init {
        // Resolve a previous interrupted load before any foreground restore can start.
        val crashedRecord = prefs.pendingLocalModelLoad()
        if (crashedRecord != null) {
            prefs.clearLocalModelLoadPending()
            prefs.setActiveLocalModelId(null)
            val wasGpu = crashedRecord.endsWith("|gpu")
            if (wasGpu) {
                prefs.setLocalModelUseGpu(false)
                mutable.update { it.copy(localModelUseGpu = false) }
            }
            val notice = if (wasGpu) {
                "检测到上次 GPU 加载端侧模型异常，已安全跳过并自动切换为 CPU 极速模式，可在设置页重新加载。"
            } else {
                "检测到上次端侧模型加载异常，已安全跳过自动恢复以防闪退，请在设置页重新选择模型。"
            }
            localModelManager.reportStatusNotice(notice)
        }
        (application as? AqaraApplication)?.lowMemoryTrimHandler = {
            localPreparation?.cancel()
            localOperations.enqueue {
                if (localModelsState.value.activeLoadedModelId != null) localModelManager.unloadModel()
            }
        }
        AutomationRuntimeBridge.handler = object : AutomationRuntimeHandler {
            override suspend fun executeRule(rule: LocalAutomationRule): String =
                executeLocalAutomationRule(rule, applyExecuteOnce = true)

            override suspend fun readSensorAttributes(endpointId: String): Map<String, String>? {
                val stored = withContext(Dispatchers.IO) { secrets.load("aqara") }
                if (stored !is ProviderSecretStore.ReadResult.Available) return null
                val credentials = McpCredentialProvider { id -> if (id == AqaraMcp.serverId) stored.value else null }
                val controller = AqaraDeviceController(SdkMcpSessionFactory(receiveServerEvents = false), credentials)
                return try {
                    val status = controller.readStatus(endpointId) ?: return null
                    val map = status.attributes.toMutableMap()
                    status.power?.let { map["on_off"] = if (it == mcp.AqaraPower.ON) "on" else "off" }
                    status.brightnessPercent?.let { map["brightness"] = it.toString() }
                    map
                } catch (_: Exception) {
                    null
                }
            }
        }
        AutomationBootstrap.sync(application)
        ProactiveRuntimeHooks.homeCardCallback = { proactiveCardsMutable.value = it }
        refreshProactiveCards()
        reloadAmapKeyStatus()
        refreshHomeLocation()

        // Scheduled AI Automation ticker (checks every 20s for matching HH:mm rules)
        viewModelScope.launch {
            val fmt = DateTimeFormatter.ofPattern("HH:mm")
            while (true) {
                delay(20_000L)
                val nowTime = LocalTime.now().format(fmt)
                val today = LocalDate.now().toString()
                val due = aiAutomationsMutable.value.filter {
                    it.enabled && it.timeHHmm == nowTime && it.lastTriggeredDate != today
                }
                for (rule in due) {
                    aiAutomationsMutable.value = aiStore.markAutomationTriggered(rule.id, today)
                    runAutomationNow(rule)
                }
            }
        }
        viewModelScope.launch {
            try {
                coroutineScope {
                    val voiceDeferred = async(Dispatchers.IO) {
                        Triple(
                            credentialStatus(secrets.load(VOICE_STT)),
                            credentialStatus(secrets.load(VOICE_TTS)),
                            credentialStatus(secrets.load(VOICE_MODELBEST)),
                        )
                    }
                    val coreDeferred = async(Dispatchers.IO) {
                        hydrateTextModelProfiles(secrets, prefs)
                        credentialStatus(secrets.load("aqara"))
                    }
                    val (stt, tts, modelBestVoice) = voiceDeferred.await()
                    mutable.update {
                        it.copy(
                            voiceStt = if (VOICE_STT !in voiceChanges) stt else it.voiceStt,
                            voiceTts = if (VOICE_TTS !in voiceChanges) tts else it.voiceTts,
                            voiceModelBest = if (VOICE_MODELBEST !in voiceChanges) modelBestVoice else it.voiceModelBest,
                        )
                    }
                    if (state.value.voiceModelBest in usableVoiceCredentials &&
                        state.value.voicePrefs.callProvider in setOf(
                            VoiceCallProvider.MODELBEST_REALTIME_O5, VoiceCallProvider.MODELBEST_REALTIME_O45,
                        ) && state.value.modelBestRealtimeModels.isEmpty()
                    ) refreshModelBestModels(silent = true)
                    val aqaraStatus = coreDeferred.await()
                    reloadTextModelState()
                    reloadCustomMcpServers()
                    mutable.update { current ->
                        current.copy(
                            aqara = if (aqaraChange == null) aqaraStatus else current.aqara,
                            appLanguage = prefs.appLanguage(),
                            autoUpdateEnabled = prefs.autoUpdateEnabled(),
                            updateManifestUrl = prefs.updateManifestUrl(),
                        )
                    }
                    if (aqaraChange == null && aqaraStatus == V3CredentialStatus.SavedLocally) {
                        refreshAqara()
                    }
                    val app = getApplication<AqaraApplication>()
                    app.backgroundUpdateManifest?.let { manifest ->
                        if (UpdateAvailability.hasNewerVersion(manifest, BuildConfig.VERSION_CODE)) {
                            mutable.update {
                                it.copy(pendingUpdate = manifest, updateMessage = app.backgroundUpdateMessage)
                            }
                        }
                    }
                    maybeCheckForUpdateOnForeground(force = false)
                }
            } finally {
                sessionHydration.complete(Unit)
            }
        }
        // Bidirectional Voice Call manager:
        // 1) Auto-endpointing: when user pauses for 1.35s after speaking in Listening state, auto-submit to LLM + TTS!
        // 2) Continuous loop: when TTS completes or NoSpeech occurs, automatically resume listening!
        viewModelScope.launch {
            voiceState.collect { st ->
                when (st) {
                    is VoiceState.Listening -> {
                        if (state.value.voicePrefs.callProvider != VoiceCallProvider.PIPELINE) {
                            return@collect
                        }
                        if (voiceCallActiveMutable.value) {
                            if (listenIdleTurnId != st.id) {
                                listenIdleTurnId = st.id
                                scheduleListenIdleTimeout {
                                    if (voiceCallActiveMutable.value) exitVoiceCall()
                                }
                            }
                        }
                        val interim = st.interim?.trim().orEmpty()
                        if (interim.isNotEmpty() && voiceCallActiveMutable.value) {
                            voiceUserCaptionMutable.value = interim
                            if (VoiceDismissMatcher.isDismiss(interim)) {
                                finishOrInterruptVoice()
                            } else if (VoiceSpeechActivity.isValidAsrSpeech(interim)) {
                                resetListenIdleTimeout {
                                    if (voiceCallActiveMutable.value) exitVoiceCall()
                                }
                            }
                            silenceAutoSubmitJob?.cancel()
                            val turnId = st.id
                            silenceAutoSubmitJob = viewModelScope.launch {
                                delay(1350)
                                val now = voiceState.value
                                if (voiceCallActiveMutable.value && foreground &&
                                    now is VoiceState.Listening && now.id == turnId && !micFinished.value
                                ) {
                                    finishOrInterruptVoice()
                                }
                            }
                        }
                    }
                    is VoiceState.Resolving,
                    is VoiceState.Speaking,
                    is VoiceState.AwaitingDeviceResult,
                    -> {
                        cancelListenIdleTimeout()
                        listenIdleTurnId = null
                        silenceAutoSubmitJob?.cancel()
                        silenceAutoSubmitJob = null
                    }
                    is VoiceState.Completed, is VoiceState.NoSpeech -> {
                        cancelListenIdleTimeout()
                        listenIdleTurnId = null
                        silenceAutoSubmitJob?.cancel()
                        silenceAutoSubmitJob = null
                        if (st is VoiceState.NoSpeech) {
                            VoiceDiagnosticLogger.logState(operationLogStore, st)
                        }
                        if (voiceEndAfterDismiss) {
                            voiceEndAfterDismiss = false
                            exitVoiceCall()
                            return@collect
                        }
                        if (state.value.voicePrefs.callProvider != VoiceCallProvider.PIPELINE) {
                            return@collect
                        }
                        if (voiceCallActiveMutable.value && state.value.voicePrefs.continuousCall && foreground) {
                            delay(350)
                            if (voiceCallActiveMutable.value && foreground && !voiceState.value.isVoiceRunning()) {
                                startVoice(confirmed = true)
                            }
                        }
                    }
                    is VoiceState.Failed -> {
                        silenceAutoSubmitJob?.cancel()
                        silenceAutoSubmitJob = null
                        VoiceDiagnosticLogger.logState(operationLogStore, st)
                        if (state.value.voicePrefs.callProvider != VoiceCallProvider.PIPELINE) {
                            return@collect
                        }
                        val presentation = voiceCallPresentation(st)
                        if (presentation.autoContinueCall && voiceCallActiveMutable.value && foreground) {
                            mutable.update { it.copy(assistantHint = presentation.statusLine) }
                            delay(700)
                            if (voiceCallActiveMutable.value && foreground && !voiceState.value.isVoiceRunning()) {
                                startVoice(confirmed = true)
                            }
                        }
                    }
                    is VoiceState.Interrupted -> {
                        cancelListenIdleTimeout()
                        listenIdleTurnId = null
                        silenceAutoSubmitJob?.cancel()
                        silenceAutoSubmitJob = null
                        VoiceDiagnosticLogger.logState(operationLogStore, st)
                    }
                    else -> {
                        cancelListenIdleTimeout()
                        listenIdleTurnId = null
                        silenceAutoSubmitJob?.cancel()
                        silenceAutoSubmitJob = null
                    }
                }
            }
        }
    }

    fun saveAqara(token: String) = changeCredential("aqara", token)
    fun removeAqara() = changeCredential("aqara", null)

    private fun activeTextProfile(): TextModelProfile? {
        val id = state.value.activeTextModelId ?: return null
        return state.value.textModelProfiles.firstOrNull { it.id == id }
    }

    private fun reloadCustomMcpServers() {
        val servers = prefs.loadCustomMcpServers()
        mutable.update { it.copy(customMcpServers = servers) }
        viewModelScope.launch { refreshCustomMcpSecretFlags(servers) }
    }

    private suspend fun refreshCustomMcpSecretFlags(servers: List<com.aqaraassistant.app.custommcp.CustomMcpServerProfile>) {
        val configured = withContext(Dispatchers.IO) {
            servers.mapNotNull { profile ->
                val stored = secrets.load(profile.secretStorageKey())
                if (stored is ProviderSecretStore.ReadResult.Available) profile.id else null
            }.toSet()
        }
        mutable.update { it.copy(customMcpSecretConfigured = configured) }
    }

    fun addCustomMcpExaPreset() {
        val preset = com.aqaraassistant.app.custommcp.CustomMcpServerProfile.exaSearchPreset()
        val already = prefs.loadCustomMcpServers().any {
            com.aqaraassistant.app.custommcp.CustomMcpServerProfile.matchesExaPreset(it) ||
                it.id == preset.id
        }
        if (already) return
        saveCustomMcpServer(preset, null)
    }

    fun saveCustomMcpServer(
        profile: com.aqaraassistant.app.custommcp.CustomMcpServerProfile,
        secret: String?,
        clearSecret: Boolean = false,
    ) {
        viewModelScope.launch {
            val normalized = com.aqaraassistant.app.custommcp.CustomMcpServerProfile.create(
                id = profile.id,
                displayName = profile.displayName,
                endpointUrl = profile.endpointUrl,
                transport = profile.transport,
                authType = profile.authType,
                customHeaderName = profile.customHeaderName,
                enabled = profile.enabled,
                tools = profile.tools,
            ) ?: run {
                android.util.Log.i("AqaraCi", "mcp-save-rejected name=${profile.displayName}")
                return@launch
            }
            android.util.Log.i("AqaraCi", "mcp-save-ok name=${normalized.displayName}")
            if (clearSecret) {
                withContext(Dispatchers.IO) { secrets.remove(normalized.secretStorageKey()) }
            }
            val secretTrim = secret?.trim().orEmpty()
            if (secretTrim.isNotEmpty()) {
                withContext(Dispatchers.IO) { secrets.save(normalized.secretStorageKey(), secretTrim) }
            }
            val merged = com.aqaraassistant.app.custommcp.CustomMcpServerProfile.dedupeLoaded(
                prefs.loadCustomMcpServers().filterNot { it.id == normalized.id } + normalized,
            )
            prefs.saveCustomMcpServers(merged)
            reloadCustomMcpServers()
            customMcpJob = coroutineContext[Job]
            applyCustomMcpTest(normalized.id)
        }
    }

    fun removeCustomMcpServer(id: String) {
        if (customMcpJob?.isActive == true) return
        customMcpJob = viewModelScope.launch {
            withContext(Dispatchers.IO) { secrets.remove(com.aqaraassistant.app.custommcp.CustomMcpServerProfile.secretStorageKey(id)) }
            prefs.saveCustomMcpServers(prefs.loadCustomMcpServers().filterNot { it.id == id })
            customMcpSchemaMap.keys.filter { it.startsWith("$id::") }.forEach { customMcpSchemaMap.remove(it) }
            mutable.update {
                it.copy(
                    customMcpServers = prefs.loadCustomMcpServers(),
                    customMcpMessages = it.customMcpMessages - id,
                    customMcpDiscovered = it.customMcpDiscovered - id,
                )
            }
        }
    }

    fun setCustomMcpServerEnabled(id: String, enabled: Boolean) {
        updateCustomMcpProfile(id) { it.copy(enabled = enabled) }
    }

    fun setCustomMcpToolEnabled(id: String, toolName: String, enabled: Boolean) {
        updateCustomMcpProfile(id) { profile ->
            profile.copy(tools = profile.tools + (toolName to enabled))
        }
    }

    fun testCustomMcpServer(id: String) {
        if (customMcpJob?.isActive == true) return
        customMcpJob = viewModelScope.launch { applyCustomMcpTest(id) }
    }

    private suspend fun applyCustomMcpTest(id: String) {
        val profile = state.value.customMcpServers.firstOrNull { it.id == id }
            ?: prefs.loadCustomMcpServers().firstOrNull { it.id == id }
            ?: return
        mutable.update { it.copy(customMcpBusyId = id) }
        try {
            val result = com.aqaraassistant.app.custommcp.CustomMcpRuntime.testConnection(profile, secrets)
            if (result.success) {
                val mergedTools = result.tools.associate { tool ->
                    tool.name to (profile.tools[tool.name] ?: true)
                }
                val mcpTools = com.aqaraassistant.app.custommcp.CustomMcpRuntime.listToolSchemas(
                    profile.copy(tools = mergedTools.mapValues { true }),
                    secrets,
                )
                customMcpSchemaMap.putAll(
                    com.aqaraassistant.app.custommcp.CustomMcpLlmBridge.mergeToolSchemasFromDiscovery(
                        customMcpSchemaMap,
                        profile,
                        mcpTools,
                    ),
                )
                updateCustomMcpProfile(id) { it.copy(tools = mergedTools) }
            }
            mutable.update {
                it.copy(
                    customMcpMessages = it.customMcpMessages + (id to result.message),
                    customMcpDiscovered = if (result.success) {
                        it.customMcpDiscovered + (id to result.tools)
                    } else {
                        it.customMcpDiscovered
                    },
                )
            }
            refreshCustomMcpSecretFlags(prefs.loadCustomMcpServers())
        } finally {
            mutable.update { state -> state.copy(customMcpBusyId = null) }
        }
    }

    private fun updateCustomMcpProfile(id: String, transform: (com.aqaraassistant.app.custommcp.CustomMcpServerProfile) -> com.aqaraassistant.app.custommcp.CustomMcpServerProfile) {
        val current = prefs.loadCustomMcpServers()
        val updated = current.map { if (it.id == id) transform(it) else it }
        prefs.saveCustomMcpServers(updated)
        reloadCustomMcpServers()
    }

    private fun resolveCustomMcpBinding(llmToolName: String): com.aqaraassistant.app.custommcp.CustomMcpToolBinding? =
        com.aqaraassistant.app.custommcp.CustomMcpLlmBridge.bindings(state.value.customMcpServers)
            .firstOrNull { it.llmToolName == llmToolName }

    /**
     * 安全工具执行适配器：
     * 1) 前置参数范围与设备归属校验；
     * 2) 高风险操作（门锁、安防、固件升级、切换家庭）必须人工弹窗确认；
     * 3) Aqara 控制写入后强制执行独立只读回读核实；
     * 4) 返回结构化 ToolExecutionOutcome 供 AgentOrchestrator 判断。
     */
    private suspend fun executeChatToolWithVerification(
        proposal: LlmToolProposal,
        originalPrompt: String,
        approvedConfirmationId: String?,
        lightTurn: LightDispatch? = null,
    ): ToolExecutionOutcome {
        val request = lightTurn?.request
        if (request is ModelLightTurn.Clarify) return ToolExecutionOutcome.Failed(request.reason)
        if (request != null && !request.accepts(proposal)) {
            return ToolExecutionOutcome.Failed("模型提交的工具、房间、目标或参数与本次请求不符，未执行。")
        }
        if (request == null && (proposal.name == BulkLightIntent.TOOL_NAME ||
                proposal.name == RoomLightLevelIntent.TOOL_NAME ||
                ((originalPrompt.isBlank() || ModelLightTurn.ambiguousGroup(originalPrompt)) &&
                    LlmDeviceControlPolicy.isDeviceWriteTool(proposal.name)))
        ) return ToolExecutionOutcome.Failed("请明确指定要操作的房间和灯具，未执行。")
        val pinnedLight = lightTurn?.takeIf { it.request is ModelLightTurn.Single }?.bindings?.values?.singleOrNull()
        val knownEndpointIds = endpointIdByKey.values.toSet()
        LlmDeviceControlPolicy.validateDeviceControlArguments(
            llmToolName = proposal.name,
            arguments = proposal.arguments,
            knownEndpointIds = knownEndpointIds,
        )?.let { err ->
            return ToolExecutionOutcome.Failed("参数校验未通过：$err")
        }
        ExplicitPowerGuard.userIntentRejection(originalPrompt, proposal.name, proposal.arguments)?.let { reason ->
            return ToolExecutionOutcome.Failed("【已拒绝】$reason")
        }

        if (proposal.name == "control_light" && pinnedLight == null) {
            val name = (proposal.arguments["device_name"] as? JsonPrimitive)?.content.orEmpty()
            val power = (proposal.arguments["action"] as? JsonPrimitive)?.content
            val requested = LightCommands.parse(originalPrompt)
            if (requested != null && requested.target.contains("灯")) {
                val available = candidates(lightsOnly = true)
                val expected = LightCommands.resolve(requested.target, available, exact = true)
                if (expected == null || expected != LightCommands.resolve(name, available)) {
                    return ToolExecutionOutcome.Failed("【已拒绝】目标与原始指令不一致或不唯一。")
                }
            }
            if (LlmDeviceControlPolicy.isAllLightsQuery(name, originalPrompt, power) &&
                BulkLightIntent.parse(originalPrompt)?.let { it.room == null && it.deviceType == null } != true
            ) return ToolExecutionOutcome.Failed("【已拒绝】未明确要求控制全屋所有灯。")
        }
        val targetBinding = if (proposal.name == "control_light") {
            val q = (proposal.arguments["device_name"] as? JsonPrimitive)?.content?.trim().orEmpty()
            findDeviceBindingByQuery(q, preferSwitchable = true)
        } else null

        if (pinnedLight != null && (pinnedLight != targetBinding || !pinnedLight.isLight)) {
            return ToolExecutionOutcome.Failed("请进一步明确要操作的灯。")
        }
        val risk = LlmDeviceControlPolicy.classifyRisk(
            llmToolName = proposal.name,
            arguments = proposal.arguments,
            targetDeviceName = targetBinding?.deviceName,
            targetDeviceType = targetBinding?.deviceType,
        )
        if (risk == McpToolRiskLevel.UNKNOWN_DENIED) {
            return ToolExecutionOutcome.Failed("工具「${proposal.name}」未在安全白名单内，默认拒绝执行。")
        }
        val expectedConfirmId = "${proposal.name}:${proposal.arguments.toString().hashCode()}"
        if (risk == McpToolRiskLevel.HIGH_RISK && approvedConfirmationId != expectedConfirmId) {
            val summary = buildString {
                append(proposal.name)
                targetBinding?.let { append("（${it.deviceName}）") }
            }
            return ToolExecutionOutcome.NeedsConfirmation(
                PendingConfirmation(
                    confirmationId = expectedConfirmId,
                    toolName = proposal.name,
                    summary = summary,
                    reason = "涉及门锁、安防、固件升级或家庭切换等高风险操作，需经您本人确认后方可执行。",
                    arguments = proposal.arguments,
                    originalPrompt = originalPrompt,
                ),
            )
        }

        if (lightTurn != null) return dispatchModelLight(lightTurn, proposal)
        val highRiskApproved = risk == McpToolRiskLevel.HIGH_RISK && approvedConfirmationId == expectedConfirmId
        val rawResult = executeChatTool(
            proposal = proposal,
            highRiskApproved = highRiskApproved,
            originalPrompt = originalPrompt,
        )
        return when {
            rawResult.contains("【结果未知】") || rawResult.contains("outcome_unknown", ignoreCase = true) ->
                ToolExecutionOutcome.OutcomeUnknown(rawResult)
            rawResult.contains("暂无法确认") || rawResult.contains("暂无法回读确认") ->
                ToolExecutionOutcome.SubmittedUnconfirmed(rawResult)
            LlmDeviceControlPolicy.toolResultLooksLikeFailure(rawResult) ||
                rawResult.startsWith("【已拒绝】") ||
                rawResult.startsWith("【参数校验失败】") ||
                rawResult.startsWith("【需要用户确认】") ->
                ToolExecutionOutcome.Failed(rawResult)
            else -> ToolExecutionOutcome.Success(rawResult, verified = true)
        }
    }

    private suspend fun executeChatTool(
        proposal: LlmToolProposal,
        highRiskApproved: Boolean = false,
        originalPrompt: String = "",
    ): String {
        when (proposal.name) {
            AqaraMcpToolNaming.LIST_RESOURCES_TOOL -> {
                val result = aqaraMcpChatRuntime.listResourcesForLlm(secrets)
                appendChat(V3ChatRole.Tool, "📎 $result".take(120))
                return result
            }
            AqaraMcpToolNaming.READ_RESOURCE_TOOL -> {
                val uri = (proposal.arguments["uri"] as? JsonPrimitive)?.content?.trim().orEmpty()
                if (uri.isEmpty()) return "请提供 resource uri。"
                val result = aqaraMcpChatRuntime.readResourceForLlm(secrets, uri)
                appendChat(V3ChatRole.Tool, "📎 已读取 MCP resource")
                return result
            }
        }
        AqaraMcpToolNaming.parseRemoteToolName(proposal.name)?.let { remote ->
            if (remote == "switch_home") clearLightFocus()
            val result = aqaraMcpChatRuntime.invokeTool(
                secrets = secrets,
                remoteToolName = remote,
                arguments = proposal.arguments,
                highRiskApproved = highRiskApproved,
            )
            appendChat(V3ChatRole.Tool, formatAqaraToolBubble(remote, result))
            if (remote.contains("control", true) || remote.contains("scene_run", true)) {
                homeNeedsStatusRefresh = true
                // 对于直接通过 MCP 工具写入的设备，补充只读回读核实
                if (remote == "device_status_control" && !LlmDeviceControlPolicy.toolResultLooksLikeFailure(result)) {
                    val readbackSummary = verifyDeviceIdsStatusAfterControl(proposal.arguments)
                    if (readbackSummary != null) {
                        return "$result\n$readbackSummary"
                    }
                }
            }
            return result
        }
        resolveCustomMcpBinding(proposal.name)?.let { binding ->
            val result = com.aqaraassistant.app.custommcp.CustomMcpRuntime.invokeTool(
                binding.profile,
                secrets,
                binding.remoteToolName,
                proposal.arguments,
            )
            appendChat(V3ChatRole.Tool, formatCustomToolBubble(binding.profile.displayName, result))
            return result
        }
        return executeSmartHomeTool(proposal, originalPrompt = originalPrompt)
    }

    private fun formatAqaraToolBubble(remoteToolName: String, rawResult: String): String {
        val actionLabel = when (remoteToolName) {
            "device_status_inquiry" -> "已查询 Aqara 设备实时状态"
            "device_base_inquiry" -> "已获取 Aqara 设备目录"
            "device_status_control", "fuzzy_device_batch_control" -> "已下发 Aqara 设备控制指令"
            "scene_run" -> "已执行 Aqara 场景"
            "automation_base_inquiry" -> "已查询自动化规则"
            "device_log_inquiry" -> "已查询设备日志"
            else -> "Aqara MCP · $remoteToolName"
        }
        return if (LlmDeviceControlPolicy.toolResultLooksLikeFailure(rawResult)) {
            "⚠ $actionLabel 未确认成功"
        } else {
            "🏠 $actionLabel"
        }
    }

    private fun formatCustomToolBubble(displayName: String, rawResult: String): String {
        val cleaned = rawResult
            .replace(Regex("</?untrusted_tool_data[^>]*>"), "")
            .trim()
            .take(64)
        return "🔍 $displayName：$cleaned"
    }

    /** 通过只读 device_status_inquiry 核实 aqara__device_status_control 写入后的真实物理状态。 */
    private suspend fun verifyDeviceIdsStatusAfterControl(arguments: JsonObject): String? {
        val ids = (arguments["device_ids"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content?.trim() }
            ?.filter { it.isNotEmpty() }
            ?.take(6)
            .orEmpty()
        if (ids.isEmpty()) return null
        kotlinx.coroutines.delay(500L)
        val readback = aqaraMcpChatRuntime.invokeTool(
            secrets = secrets,
            remoteToolName = "device_status_inquiry",
            arguments = buildJsonObject {
                put("device_ids", buildJsonArray { ids.forEach { add(JsonPrimitive(it)) } })
            },
        )
        return "【独立回读核实】$readback"
    }

    fun approvePendingToolConfirmation() {
        val pending = pendingToolConfirmationMutable.value ?: return
        pendingToolConfirmationMutable.value = null
        if (!foreground || assistantTurn?.isActive == true) return
        val profileLabel = activeTextProfile()?.name ?: "AI"
        assistantTurn = viewModelScope.launch {
            mutable.update {
                it.copy(
                    assistantMode = V3AssistantMode.Processing,
                    assistantText = null,
                    assistantHint = "$profileLabel 正在执行已确认操作…",
                )
            }
            val reply = executeLlmWithHomeTools(
                prompt = pending.originalPrompt,
                forVoice = false,
                approvedConfirmationId = pending.confirmationId,
            )
            ensureActive()
            mutable.update {
                it.copy(assistantMode = V3AssistantMode.Idle, assistantText = reply, assistantHint = null)
            }
            speakTextReplyIfEnabled(reply)
        }
    }

    fun rejectPendingToolConfirmation() {
        val pending = pendingToolConfirmationMutable.value ?: return
        pendingToolConfirmationMutable.value = null
        val msg = "已取消高风险操作「${pending.summary}」，未对设备执行任何变更。"
        appendChat(V3ChatRole.Assistant, msg)
    }

    private suspend fun reloadTextModelState() {
        val profiles = withContext(Dispatchers.IO) { hydrateTextModelProfiles(secrets, prefs) }
        val statuses = withContext(Dispatchers.IO) {
            profiles.associate { profile ->
                profile.id to credentialStatus(secrets.load(profile.secretStorageKey()))
            }
        }
        val active = prefs.activeTextModelId()?.takeIf { id -> profiles.any { it.id == id } }
            ?: profiles.firstOrNull()?.id
        if (active != prefs.activeTextModelId()) prefs.setActiveTextModelId(active)
        mutable.update {
            it.copy(
                textModelProfiles = profiles,
                activeTextModelId = active,
                textModelStatusById = statuses,
            )
        }
    }

    fun saveTextModelProfile(profile: TextModelProfile, apiKey: String) {
        if (textModelChange?.isActive == true) return
        cancelAssistant()
        textModelChange = viewModelScope.launch {
            val ensured = withContext(Dispatchers.IO) { hydrateTextModelProfiles(secrets, prefs) }
            val profiles = ensured.filterNot { it.id == profile.id } + profile
            val keyTrim = apiKey.trim()
            if (keyTrim.isNotEmpty()) {
                val write = withContext(Dispatchers.IO) { secrets.save(profile.secretStorageKey(), keyTrim) }
                if (write != ProviderSecretStore.WriteResult.Saved) return@launch
            }
            prefs.saveTextModelProfiles(profiles)
            if (prefs.activeTextModelId() == null) prefs.setActiveTextModelId(profile.id)
            reloadTextModelState()
        }
    }

    fun clearTextModelApiKey(id: String) {
        if (id.isBlank()) return
        if (textModelChange?.isActive == true) return
        textModelChange = viewModelScope.launch {
            withContext(Dispatchers.IO) { secrets.remove(TextModelProfile.secretStorageKey(id)) }
            reloadTextModelState()
        }
    }

    fun removeTextModelProfile(id: String) {
        if (TextModelBuiltinProfiles.isBuiltinProfileId(id)) return
        if (textModelChange?.isActive == true) return
        textModelChange = viewModelScope.launch {
            val profiles = prefs.loadTextModelProfiles().filterNot { it.id == id }
            withContext(Dispatchers.IO) { secrets.remove(TextModelProfile.secretStorageKey(id)) }
            prefs.saveTextModelProfiles(profiles)
            withContext(Dispatchers.IO) { hydrateTextModelProfiles(secrets, prefs) }
            reloadTextModelState()
        }
    }

    fun setActiveTextModel(id: String) {
        clearLightFocus()
        if (state.value.textModelProfiles.none { it.id == id }) return
        prefs.setActiveTextModelId(id)
        mutable.update { it.copy(activeTextModelId = id) }
    }

    fun testTextModelConnection(id: String) {
        val profile = state.value.textModelProfiles.firstOrNull { it.id == id } ?: return
        viewModelScope.launch {
            val result = executeLlmWithHomeTools("回复 OK", forVoice = false)
            mutable.update {
                it.copy(updateMessage = if (result.contains("OK", ignoreCase = true) || result.length > 2) {
                    "${profile.name} 连接正常"
                } else result.take(120))
            }
        }
    }

    fun checkForUpdate() {
        updateJob?.cancel()
        updateJob = viewModelScope.launch {
            applyUpdateCheckResult(
                AppUpdateChecker(getApplication()).checkForUpdate(
                    prefs.updateManifestUrl(),
                    BuildConfig.VERSION_CODE,
                ),
                userInitiated = true,
            )
            prefs.setLastUpdateCheckAtMs(System.currentTimeMillis())
        }
    }

    fun maybeCheckForUpdateOnForeground(force: Boolean = false) {
        val url = prefs.updateManifestUrl()
        if (!UpdateAvailability.isManifestUrlConfigured(url)) return
        val now = System.currentTimeMillis()
        val due = force || now - prefs.lastUpdateCheckAtMs() >= UpdateAvailability.CHECK_INTERVAL_MS
        if (!due) return
        updateJob?.cancel()
        updateJob = viewModelScope.launch {
            applyUpdateCheckResult(
                AppUpdateChecker(getApplication()).checkForUpdate(url, BuildConfig.VERSION_CODE),
                userInitiated = false,
            )
            prefs.setLastUpdateCheckAtMs(System.currentTimeMillis())
        }
    }

    private fun applyUpdateCheckResult(check: UpdateCheckResult, userInitiated: Boolean) {
        when (check) {
            UpdateCheckResult.Unavailable -> if (userInitiated) {
                mutable.update {
                    it.copy(updateMessage = getApplication<Application>().getString(R.string.update_unavailable))
                }
            }
            is UpdateCheckResult.UpToDate -> mutable.update {
                it.copy(
                    pendingUpdate = null,
                    updateMessage = if (userInitiated) {
                        getApplication<Application>().getString(R.string.update_up_to_date, check.remoteVersion)
                    } else {
                        it.updateMessage
                    },
                )
            }
            is UpdateCheckResult.UpdateAvailable -> {
                mutable.update {
                    it.copy(
                        pendingUpdate = check.manifest,
                        updateBannerDismissed = false,
                        updateMessage = if (userInitiated) {
                            getApplication<Application>().getString(R.string.update_available, check.manifest.version)
                        } else {
                            it.updateMessage
                        },
                        updateFlow = if (userInitiated) {
                            AppUpdateFlowUiState.Confirm(check.manifest)
                        } else {
                            it.updateFlow
                        },
                    )
                }
            }
        }
    }

    fun dismissUpdateBannerForSession() {
        mutable.update { it.copy(updateBannerDismissed = true) }
    }

    fun openUpdateConfirmFlow() {
        val manifest = state.value.pendingUpdate ?: return
        if (!UpdateAvailability.hasNewerVersion(manifest, BuildConfig.VERSION_CODE)) return
        mutable.update { it.copy(updateFlow = AppUpdateFlowUiState.Confirm(manifest)) }
    }

    fun dismissUpdateFlowUi() {
        updateDownloadJob?.cancel()
        updateDownloadJob = null
        mutable.update { it.copy(updateFlow = AppUpdateFlowUiState.Idle) }
    }

    fun dismissUpdateFlowAndBanner() {
        dismissUpdateBannerForSession()
        dismissUpdateFlowUi()
    }

    fun startPendingUpdateDownload() {
        val manifest = when (val flow = state.value.updateFlow) {
            is AppUpdateFlowUiState.Confirm -> flow.manifest
            is AppUpdateFlowUiState.Failed -> flow.manifest
            is AppUpdateFlowUiState.Downloading -> return
            is AppUpdateFlowUiState.NeedInstallPermission -> flow.manifest
            AppUpdateFlowUiState.Idle -> state.value.pendingUpdate
        } ?: return
        updateDownloadJob?.cancel()
        updateDownloadJob = viewModelScope.launch {
            val context = getApplication<Application>()
            val appMsg = context.getString(R.string.update_downloading)
            mutable.update {
                it.copy(
                    updateFlow = AppUpdateFlowUiState.Downloading(manifest, 0f, 0L, null),
                    updateMessage = appMsg,
                )
            }
            val checker = AppUpdateChecker(context)
            val result = try {
                checker.downloadAndVerify(
                    manifest,
                    onProgress = { progress: ApkDownloadProgress ->
                        val fraction = progress.totalBytes?.takeIf { it > 0L }?.let { total ->
                            (progress.bytesRead.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                        } ?: 0f
                        mutable.update { st ->
                            st.copy(
                                updateFlow = AppUpdateFlowUiState.Downloading(
                                    manifest,
                                    fraction,
                                    progress.bytesRead,
                                    progress.totalBytes,
                                ),
                            )
                        }
                    },
                    isCancelled = { !coroutineContext.isActive },
                )
            } catch (_: kotlinx.coroutines.CancellationException) {
                ApkDownloadResult.Cancelled
            }
            when (result) {
                ApkDownloadResult.Cancelled -> {
                    mutable.update {
                        it.copy(
                            updateFlow = AppUpdateFlowUiState.Failed(manifest, AppUpdateFlowUiState.FailKind.Cancelled),
                            updateMessage = context.getString(R.string.update_download_cancelled),
                        )
                    }
                }
                ApkDownloadResult.HashMismatch -> {
                    mutable.update {
                        it.copy(
                            updateFlow = AppUpdateFlowUiState.Failed(manifest, AppUpdateFlowUiState.FailKind.HashMismatch),
                            updateMessage = context.getString(R.string.update_hash_failed),
                        )
                    }
                }
                ApkDownloadResult.NetworkError -> {
                    mutable.update {
                        it.copy(
                            updateFlow = AppUpdateFlowUiState.Failed(manifest, AppUpdateFlowUiState.FailKind.Network),
                            updateMessage = context.getString(R.string.update_download_failed),
                        )
                    }
                }
                is ApkDownloadResult.Ready -> {
                    val canInstall = AppPermissionStatus.canRequestPackageInstalls(context)
                    val next = AppUpdateFlowTransitions.afterDownloadResult(manifest, result, canInstall)
                    if (canInstall) {
                        launchApkInstaller(context, result.file)
                        stagedInstallApk = null
                        mutable.update { it.copy(updateFlow = AppUpdateFlowUiState.Idle, updateMessage = null) }
                    } else {
                        stagedInstallApk = result.file
                        mutable.update {
                            it.copy(
                                updateFlow = next,
                                updateMessage = context.getString(R.string.update_install_need_permission),
                            )
                        }
                    }
                }
            }
        }
    }

    fun cancelUpdateDownload() {
        updateDownloadJob?.cancel()
        updateDownloadJob = null
    }

    fun openApkDownloadInBrowser(manifest: AppUpdateManifest) {
        val context = getApplication<Application>()
        try {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(manifest.apkUrl)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                },
            )
        } catch (_: Exception) {
            mutable.update { it.copy(updateMessage = context.getString(R.string.update_download_failed)) }
        }
    }

    fun openUpdateInstallPermissionSettings() {
        openPermissionSettings(AppPermissionKind.InstallPackages)
    }

    fun resumeUpdateInstallAfterPermission() {
        val context = getApplication<Application>()
        if (!AppPermissionStatus.canRequestPackageInstalls(context)) return
        val flow = state.value.updateFlow
        val apk = when (flow) {
            is AppUpdateFlowUiState.NeedInstallPermission -> flow.apkFile
            else -> stagedInstallApk
        } ?: return
        launchApkInstaller(context, apk)
        stagedInstallApk = null
        mutable.update { it.copy(updateFlow = AppUpdateFlowUiState.Idle, updateMessage = null) }
    }

    private fun launchApkInstaller(context: Application, file: java.io.File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
    }

    @Deprecated("Use startPendingUpdateDownload via openUpdateConfirmFlow", ReplaceWith("startPendingUpdateDownload()"))
    fun installPendingUpdate() = startPendingUpdateDownload()

    fun setAutoUpdateEnabled(enabled: Boolean) {
        prefs.setAutoUpdateEnabled(enabled)
        mutable.update { it.copy(autoUpdateEnabled = enabled) }
    }

    fun setUpdateManifestUrl(url: String) {
        prefs.setUpdateManifestUrl(url)
        mutable.update { it.copy(updateManifestUrl = prefs.updateManifestUrl()) }
    }

    fun selectAppLanguage(preference: AppLanguagePreference) {
        prefs.setAppLanguage(preference)
        mutable.update { it.copy(appLanguage = preference) }
        getApplication<AqaraApplication>().applyLanguage(preference)
    }

    internal fun openPermissionSettings(kind: AppPermissionKind) {
        val context = getApplication<Application>()
        try {
            context.startActivity(AppPermissionStatus.settingsIntent(context, kind))
        } catch (_: Exception) {}
    }

    fun handlePermissionRow(
        activity: ComponentActivity,
        kind: AppPermissionKind,
        launch: (Array<String>) -> Unit,
    ) {
        if (kind == AppPermissionKind.BackgroundLocation &&
            !AppPermissionStatus.hasFineLocation(activity) &&
            !AppPermissionStatus.hasCoarseLocation(activity)
        ) {
            handlePermissionRow(activity, AppPermissionKind.FineLocation, launch)
            return
        }
        val perms = PermissionRequestHelper.runtimePermissions(kind, activity)
        if (kind == AppPermissionKind.Notifications) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val postPerms = arrayOf(Manifest.permission.POST_NOTIFICATIONS)
                if (PermissionRequestHelper.shouldRedirectToSettings(
                        activity,
                        postPerms,
                        prefs.wasPermissionAsked(kind),
                    )
                ) {
                    openPermissionSettings(kind)
                    return
                }
                if (!AppPermissionStatus.hasPostNotificationsRuntime(activity)) {
                    prefs.markPermissionAsked(kind)
                    launch(postPerms)
                    return
                }
            }
            if (!NotificationManagerCompat.from(activity).areNotificationsEnabled()) {
                openPermissionSettings(kind)
            }
            return
        }
        if (!PermissionRequestHelper.usesRuntimeRequest(kind, activity)) {
            openPermissionSettings(kind)
            return
        }
        if (PermissionRequestHelper.shouldRedirectToSettings(activity, perms, prefs.wasPermissionAsked(kind))) {
            openPermissionSettings(kind)
            return
        }
        prefs.markPermissionAsked(kind)
        launch(perms)
    }

    private suspend fun formatCurrentLocationForLlm(force: Boolean): String {
        val chip = withContext(Dispatchers.IO) { homeLocationResolver.resolve(force) }
        homeLocationMutable.value = chip
        return when (chip) {
            HomeLocationChip.Unauthorized ->
                "尚未授予定位权限。请在本 App「我的」→「权限与授权」中开启定位（精确或粗略位置）。"
            HomeLocationChip.Unavailable ->
                "暂时无法解析当前位置。请确认系统定位服务已开启后重试。"
            HomeLocationChip.Locating -> "正在定位，请稍后再问一次。"
            is HomeLocationChip.Ready ->
                if (chip.label.isBlank()) "已定位，但暂无城市/区县描述。"
                else "当前大致位置：${chip.label}"
        }
    }

    fun refreshHomeLocation(force: Boolean = false) {
        if (!foreground) return
        viewModelScope.launch {
            if (!force &&
                homeLocationMutable.value is HomeLocationChip.Ready &&
                !prefs.isHomeLocationCacheStale()
            ) {
                return@launch
            }
            if (homeLocationMutable.value !is HomeLocationChip.Ready || force) {
                homeLocationMutable.value = HomeLocationChip.Locating
            }
            homeLocationMutable.value = withContext(Dispatchers.IO) {
                homeLocationResolver.resolve(force)
            }
        }
    }

    fun saveAmapWebKey(key: String) {
        viewModelScope.launch {
            val trimmed = key.trim()
            if (trimmed.length in 8..128 && trimmed.all { it in '!'..'~' }) {
                withContext(Dispatchers.IO) { secrets.save(PermissionRequestHelper.AMAP_SECRET_KEY, trimmed) }
            }
            reloadAmapKeyStatus()
            refreshHomeLocation(force = true)
        }
    }

    fun removeAmapWebKey() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { secrets.remove(PermissionRequestHelper.AMAP_SECRET_KEY) }
            reloadAmapKeyStatus()
        }
    }

    internal fun reloadAmapKeyStatus() {
        viewModelScope.launch {
            val configured = withContext(Dispatchers.IO) {
                secrets.load(PermissionRequestHelper.AMAP_SECRET_KEY) is ProviderSecretStore.ReadResult.Available
            }
            mutable.update { it.copy(amapWebKeyConfigured = configured) }
        }
    }

    fun saveVoiceStt(key: String) = changeVoiceCredential(VOICE_STT, key)
    fun saveVoiceTts(key: String) = changeVoiceCredential(VOICE_TTS, key)
    fun saveVoiceModelBest(key: String) = changeVoiceCredential(VOICE_MODELBEST, key)
    fun removeVoiceStt() = changeVoiceCredential(VOICE_STT, null)
    fun removeVoiceTts() = changeVoiceCredential(VOICE_TTS, null)
    fun removeVoiceModelBest() = changeVoiceCredential(VOICE_MODELBEST, null)

    fun cycleVoiceSttProvider() {
        // Legacy ModelBest choice stays visible until the user explicitly changes it.
        val entries = listOf(VoiceSttProvider.DOUBAO, VoiceSttProvider.ON_DEVICE)
        val cur = entries.indexOf(state.value.voicePrefs.sttProvider)
        val next = entries[(cur + 1) % entries.size]
        val updated = prefs.updateVoicePreferences { it.copy(sttProvider = next) }
        mutable.update { it.copy(voicePrefs = updated, assistantHint = null) }
    }

    fun setModelBestRealtimeModelId(rawId: String) {
        val cleaned = rawId.trim()
        if (cleaned.isEmpty()) return
        interruptVoice()
        val callProv = state.value.voicePrefs.callProvider
        val updateO5 = callProv == VoiceCallProvider.MODELBEST_REALTIME_O5 ||
            ModelBestModelCatalog.isO5ModelId(cleaned)
        val updated = prefs.updateVoicePreferences { p ->
            if (updateO5) p.copy(modelBestRealtimeModel = cleaned)
            else p.copy(modelBestRealtimeO45Model = cleaned)
        }
        mutable.update {
            it.copy(
                voicePrefs = updated,
                modelBestModelsHint = "当前面壁实时模型已设为：$cleaned",
            )
        }
    }

    fun refreshModelBestModels(silent: Boolean = false) {
        viewModelScope.launch {
            val apiKey = localSpeechKey(VOICE_MODELBEST)
            if (apiKey.isNullOrBlank()) {
                if (!silent) {
                    mutable.update {
                        it.copy(modelBestModelsBusy = false, modelBestModelsHint = "请先保存面壁 ModelBest 语音 API Key")
                    }
                }
                return@launch
            }
            if (!silent) {
                mutable.update { it.copy(modelBestModelsBusy = true, modelBestModelsHint = "正在读取 /v1/models…") }
            }
            val result = ModelBestModelCatalog().fetchAvailableModels(apiKey)
            result.onSuccess { discovered ->
                val curPrefs = state.value.voicePrefs
                val updatedPrefs = prefs.updateVoicePreferences { p ->
                    val nextO5 = if (p.modelBestRealtimeModel in discovered.allIds) {
                        p.modelBestRealtimeModel
                    } else {
                        discovered.preferredO5Id ?: discovered.realtimeIds.firstOrNull() ?: p.modelBestRealtimeModel
                    }
                    val nextO45 = if (p.modelBestRealtimeO45Model in discovered.allIds) {
                        p.modelBestRealtimeO45Model
                    } else {
                        discovered.preferredO45Id ?: discovered.realtimeIds.firstOrNull() ?: p.modelBestRealtimeO45Model
                    }
                    val nextTts = if (p.modelBestTtsModel in discovered.allIds) {
                        p.modelBestTtsModel
                    } else {
                        discovered.preferredTtsId ?: p.modelBestTtsModel
                    }
                    p.copy(
                        modelBestRealtimeModel = nextO5,
                        modelBestRealtimeO45Model = nextO45,
                        modelBestTtsModel = nextTts,
                    )
                }
                val hint = if (discovered.realtimeIds.isNotEmpty()) {
                    "已发现 ${discovered.realtimeIds.size} 个实时模型：${discovered.realtimeIds.joinToString("、")}"
                } else {
                    "账号下未发现实时模型（共返回 ${discovered.allIds.size} 个模型）：${discovered.allIds.take(5).joinToString("、")}"
                }
                mutable.update {
                    it.copy(
                        voicePrefs = updatedPrefs,
                        modelBestRealtimeModels = discovered.realtimeIds,
                        modelBestModelsBusy = false,
                        modelBestModelsHint = hint,
                    )
                }
            }.onFailure { err ->
                mutable.update {
                    it.copy(
                        modelBestModelsBusy = false,
                        modelBestModelsHint = if (silent) it.modelBestModelsHint else (err.message ?: "读取模型列表失败"),
                    )
                }
            }
        }
    }

    fun cycleVoiceTtsProvider() {
        val next = when (state.value.voicePrefs.ttsProvider) {
            VoiceTtsProvider.DOUBAO -> VoiceTtsProvider.MODELBEST
            VoiceTtsProvider.MODELBEST -> VoiceTtsProvider.DOUBAO
        }
        val updated = prefs.updateVoicePreferences { it.copy(ttsProvider = next) }
        mutable.update { it.copy(voicePrefs = updated, voiceTestHint = null) }
    }

    fun cycleVoiceCallProvider() {
        interruptVoice()
        val entries = VoiceCallProvider.entries
        val cur = entries.indexOf(state.value.voicePrefs.callProvider).coerceAtLeast(0)
        val next = entries[(cur + 1) % entries.size]
        val updated = prefs.updateVoicePreferences { it.copy(callProvider = next) }
        mutable.update { it.copy(voicePrefs = updated) }
    }

    fun cycleModelBestTtsStyle() {
        val styles = VoicePreferences.ModelBestTtsStyles
        val cur = styles.indexOfFirst { it.id == state.value.voicePrefs.modelBestTtsStyle }.coerceAtLeast(0)
        val next = styles[(cur + 1) % styles.size]
        val updated = prefs.updateVoicePreferences { it.copy(modelBestTtsStyle = next.id) }
        mutable.update { it.copy(voicePrefs = updated) }
    }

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
                when (provider) {
                    VOICE_STT -> it.copy(voiceStt = status)
                    VOICE_MODELBEST -> it.copy(voiceModelBest = status)
                    else -> it.copy(voiceTts = status)
                }
            }
            if (provider == VOICE_MODELBEST && status in usableVoiceCredentials) {
                refreshModelBestModels(silent = true)
            }
        }
    }

    private fun changeCredential(provider: String, secret: String?) {
        if (provider == "aqara") {
            if (aqaraChange?.isActive == true) return
            closeSceneShape()
            clearLight()
            deviceSyncJob?.cancel()
            latestSnapshot = null
            clearLightFocus()
            deviceBindings = emptyMap()
            endpointIdByKey.clear()
            deviceStatusesByKey.clear()
            syncedScenes = emptyList()
            sceneById.clear()
            refresh?.cancel()
            mutable.update { it.copy(home = V3HomeUiState(), loading = false, savingAqara = true, connectionHint = null, aqaraHomeChoices = emptyList()) }
        } else {
            cancelAssistant()
        }
        val job = viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                if (provider == "aqara") aqaraMcpChatRuntime.shutdown()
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
                else current
            }
        }
        if (provider == "aqara") aqaraChange = job
    }

    internal fun closeSceneShape() {
        ++sceneProbeEpoch
        sceneProbeJob?.cancel()
        sceneProbeJob = null
        sceneRunJob?.cancel()
        sceneRunJob = null
        sceneShape.value = V3SceneUiState.AwaitingCatalog
    }

    private suspend fun loadScenesInternal(): AqaraSceneCatalogResult {
        val stored = withContext(Dispatchers.IO) { secrets.load("aqara") }
        if (stored !is ProviderSecretStore.ReadResult.Available) {
            return AqaraSceneCatalogResult.Unavailable(AqaraCatalogProblem.UNAVAILABLE)
        }
        val credentials = McpCredentialProvider { id -> if (id == AqaraMcp.serverId) stored.value else null }
        val catalog = AqaraHomeCatalog(SdkMcpSessionFactory(receiveServerEvents = false), credentials)
        return try {
            catalog.readScenes().also { res ->
                if (res is AqaraSceneCatalogResult.Ready) {
                    syncedScenes = res.scenes
                    sceneById.clear()
                    res.scenes.forEachIndexed { idx, s -> sceneById["scene-$idx"] = s }
                }
            }
        } finally {
            withContext(NonCancellable) { catalog.close() }
        }
    }

    private suspend fun runSceneInternal(scene: AqaraCatalogScene): Boolean {
        val stored = withContext(Dispatchers.IO) { secrets.load("aqara") }
        if (stored !is ProviderSecretStore.ReadResult.Available) return false
        val credentials = McpCredentialProvider { id -> if (id == AqaraMcp.serverId) stored.value else null }
        val catalog = AqaraHomeCatalog(SdkMcpSessionFactory(receiveServerEvents = false), credentials)
        return try {
            val ok = catalog.runScene(scene)
            if (ok && prefs.proactiveIntelligencePrefs().enabled) {
                com.aqaraassistant.app.proactive.ProactiveOperationLogger.logSceneRun(
                    getApplication(),
                    scene.name,
                    scene.name,
                )
            }
            ok
        } finally {
            withContext(NonCancellable) { catalog.close() }
        }
    }

    internal fun loadScenes() {
        if (!foreground || state.value.aqara != V3CredentialStatus.Verified ||
            state.value.home.home == null || sceneProbeJob?.isActive == true ||
            refresh?.isActive == true || aqaraChange?.isActive == true
        ) return
        val epoch = ++sceneProbeEpoch
        sceneShape.value = V3SceneUiState.Loading
        sceneProbeJob = viewModelScope.launch {
            val result = try {
                loadScenesInternal()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                AqaraSceneCatalogResult.Unavailable(AqaraCatalogProblem.UNAVAILABLE)
            }
            ensureActive()
            if (foreground && sceneProbeEpoch == epoch) {
                sceneShape.value = when (result) {
                    is AqaraSceneCatalogResult.Ready -> if (result.scenes.isEmpty()) {
                        V3SceneUiState.ConfirmedEmpty
                    } else {
                        val items = result.scenes.mapIndexed { idx, scene -> V3SceneItem("scene-$idx", scene.name) }
                        V3SceneUiState.Ready(items)
                    }
                    is AqaraSceneCatalogResult.Unavailable -> V3SceneUiState.Failed(when (result.problem) {
                        AqaraCatalogProblem.HOME_SELECTION_REQUIRED -> "请在家庭连接中选择家庭，再重新加载场景。"
                        AqaraCatalogProblem.UNRECOGNIZED_REPLY, AqaraCatalogProblem.INCONSISTENT_REPLY ->
                            "应用无法识别 Aqara 返回的场景列表。"
                        else -> "暂时无法读取 Aqara 场景，可以重试。"
                    })
                }
            }
        }
    }

    internal fun runScene(item: V3SceneItem) {
        val current = sceneShape.value as? V3SceneUiState.Ready ?: return
        if (!foreground || sceneRunJob?.isActive == true) return
        val target = sceneById[item.id] ?: return
        sceneShape.value = current.copy(runningSceneId = item.id, feedback = "正在执行「${item.name}」…")
        sceneRunJob = viewModelScope.launch {
            val ok = try {
                runSceneInternal(target)
            } catch (c: CancellationException) {
                throw c
            } catch (_: Exception) {
                false
            }
            ensureActive()
            val latest = sceneShape.value as? V3SceneUiState.Ready ?: return@launch
            sceneShape.value = latest.copy(
                runningSceneId = null,
                feedback = if (ok) "✓ 已执行「${item.name}」" else "✕ 执行「${item.name}」失败，请重试",
            )
            if (ok) syncAllDeviceStatusesInBackground()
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
        deviceSyncJob?.cancel()
        latestSnapshot = null
        clearLightFocus()
        deviceBindings = emptyMap()
        endpointIdByKey.clear()
        deviceStatusesByKey.clear()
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
            } catch (c: CancellationException) {
                throw c
            } catch (_: Exception) {
                AqaraCatalogResult.Unavailable(AqaraCatalogProblem.UNAVAILABLE)
            } finally {
                withContext(NonCancellable) { catalog.close() }
            }
            ensureActive()
            val snapshot = (result as? AqaraCatalogResult.Ready)?.snapshot
            latestSnapshot = snapshot
            val projected = snapshot?.let(::toUiState)
            deviceBindings = projected?.second.orEmpty()
            mutable.update { old ->
                when (result) {
                    is AqaraCatalogResult.Ready -> old.copy(
                        home = projected?.first ?: V3HomeUiState(),
                        aqara = V3CredentialStatus.Verified,
                        loading = false,
                        connectionHint = "✓ 已配置成功，正在同步全部设备与传感器实时状态…",
                    )
                    is AqaraCatalogResult.Unavailable -> old.copy(
                        home = V3HomeUiState(),
                        aqara = V3CredentialStatus.SavedLocally,
                        loading = false,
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
            if (result is AqaraCatalogResult.Ready) {
                syncAllDeviceStatusesInBackground()
                viewModelScope.launch {
                    try { loadScenesInternal() } catch (_: Exception) {}
                }
            }
        }
    }

    fun maybeAutoRefreshStatuses(force: Boolean = false) {
        if (!foreground || state.value.aqara != V3CredentialStatus.Verified) return
        if (deviceBindings.isEmpty() || deviceSyncJob?.isActive == true) return
        val now = System.currentTimeMillis()
        if (force || homeNeedsStatusRefresh || now - lastStatusSyncAtMs > 12_000L) {
            homeNeedsStatusRefresh = false
            syncAllDeviceStatusesInBackground()
        }
    }

    private fun syncAllDeviceStatusesInBackground() {
        val bindingsSnapshot = deviceBindings.toMap()
        if (bindingsSnapshot.isEmpty()) return
        lastStatusSyncAtMs = System.currentTimeMillis()
        homeNeedsStatusRefresh = false
        deviceSyncJob?.cancel()
        deviceSyncJob = viewModelScope.launch {
            val stored = withContext(Dispatchers.IO) { secrets.load("aqara") }
            if (stored !is ProviderSecretStore.ReadResult.Available) return@launch
            val credentials = McpCredentialProvider { id -> if (id == AqaraMcp.serverId) stored.value else null }
            val controller = AqaraDeviceController(SdkMcpSessionFactory(receiveServerEvents = false), credentials)
            try {
                val discovered = controller.discoverAll() ?: return@launch
                for ((key, binding) in bindingsSnapshot) {
                    ensureActive()
                    val ep = discovered.firstOrNull { it.matchesCatalogId(binding.catalogId) }
                        ?: discovered.firstOrNull {
                            it.deviceName == binding.deviceName && it.endpointName == binding.endpointName
                        } ?: continue
                    endpointIdByKey[key] = ep.id
                    val status = controller.readStatus(ep.id)
                    if (status != null) {
                        val pending = pendingPowerWriteByKey[key]
                        val pendingActive = pending != null && System.currentTimeMillis() < pending.second
                        deviceStatusesByKey[key] = DevicePowerStateMerge.mergeBackgroundPoll(
                            deviceStatusesByKey[key],
                            status,
                            pending?.first,
                            pendingActive,
                        )
                        pending?.let { p ->
                            if (status.power == p.first) clearPendingPower(key, p.first)
                        }
                        rebuildHomeFromSnapshot()
                    }
                }
                lastStatusSyncAtMs = System.currentTimeMillis()
                mutable.update { it.copy(connectionHint = "✓ 家庭与全部设备实时状态已同步。") }
            } catch (c: CancellationException) {
                throw c
            } catch (_: Exception) {
                // Keep synced device catalog even if individual reads fail
            } finally {
                withContext(NonCancellable) { controller.close() }
            }
        }
    }

    private fun rebuildHomeFromSnapshot() {
        val snapshot = latestSnapshot ?: return
        val selectedRoomId = state.value.home.home?.selectedRoomId
        val (projected, bindings) = toUiState(snapshot)
        deviceBindings = bindings
        val withSelection = projected.copy(
            home = projected.home?.copy(selectedRoomId = selectedRoomId),
        )
        mutable.update { it.copy(home = withSelection) }
    }

    fun sendText(input: String) {
        val prompt = input.trim()
        if (!foreground || assistantTurn?.isActive == true || voiceState.value.isVoiceRunning() ||
            voicePrepare?.isActive == true
        ) return
        val localLoaded = localModelsState.value.activeLoadedModelId != null ||
            localModelsState.value.entries.any { it.state == LocalModelInstallState.LOADING } ||
            canAutoReloadSavedLocalModel() != null
        if (!state.value.isWorkModelReady(localLoaded) || textModelChange?.isActive == true) return
        showVoice.value = false
        if (prompt.isBlank() || prompt.length > 2000 ||
            Regex("(?i)(sk-[a-z0-9_-]{12,}|AIza[a-z0-9_-]{20,})").containsMatchIn(prompt)
        ) {
            mutable.update { it.copy(assistantMode = V3AssistantMode.Error,
                assistantHint = "请输入不含密钥、且不超过 2000 字的消息。") }
            return
        }
        appendChat(V3ChatRole.User, prompt)
        autoSpeakJob?.cancel()
        val profileLabel = currentModelBadgeLabel()
        val prevLocalStats = localModelsState.value.lastInferenceStats
        assistantTurn = viewModelScope.launch {
            mutable.update { it.copy(assistantMode = V3AssistantMode.Processing, assistantText = null,
                assistantHint = "$profileLabel 正在思考…") }
            try {
                val started = SystemClock.elapsedRealtime()
                var lightMs: Long? = null
                val reply = executeLlmWithHomeTools(prompt, forVoice = false, onLightReply = {
                    lightMs = SystemClock.elapsedRealtime() - started
                })
                ensureActive()
                val newLocalStats = localModelsState.value.lastInferenceStats
                val statsHint = lightMs?.let {
                    "灯光请求 · 总耗时 " + String.format(java.util.Locale.US, "%.1fs", it / 1000.0)
                } ?: if (newLocalStats != null && newLocalStats !== prevLocalStats) {
                    val ttftSec = String.format(java.util.Locale.US, "%.1fs", (newLocalStats.firstVisibleMs ?: newLocalStats.ttftMs) / 1000.0)
                    val tpsStr = String.format(java.util.Locale.US, "%.1f tok/s", newLocalStats.decodeTokensPerSecond)
                    val backendTag = newLocalStats.backendInfo.substringBefore('(').trim()
                        .takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
                    "端侧完成 · ${if (newLocalStats.firstVisibleMs != null) "首字" else "首片"} $ttftSec · 生成 $tpsStr · ${newLocalStats.generatedTokens} tok$backendTag"
                } else {
                    null
                }
                mutable.update { it.copy(assistantMode = V3AssistantMode.Idle, assistantText = reply, assistantHint = statsHint) }
                speakTextReplyIfEnabled(reply)
            } finally {
                mutable.update { cur ->
                    if (cur.assistantMode == V3AssistantMode.Processing) {
                        cur.copy(assistantMode = V3AssistantMode.Idle, assistantHint = null)
                    } else {
                        cur
                    }
                }
            }
        }
    }

    fun cancelAssistant() {
        clearLightFocus()
        localModelManager.cancelActiveInference()
        activeToolStatusMutable.value = null
        interruptVoice()
        autoSpeakJob?.cancel()
        autoSpeakJob = null
        voiceCallActiveMutable.value = false
        showVoice.value = false
        assistantTurn?.cancel()
        assistantTurn = null
        mutable.update { it.copy(assistantMode = V3AssistantMode.Idle, assistantText = null, assistantHint = null) }
    }

    fun abortCurrentAgentTask() {
        clearLightFocus()
        localModelManager.cancelActiveInference()
        activeToolStatusMutable.value = null
        assistantTurn?.cancel()
        assistantTurn = null
        stopAssistFloatingVoice()
        mutable.update { it.copy(assistantMode = V3AssistantMode.Idle, assistantHint = "任务已中止") }
    }

    fun currentModelBadgeLabel(): String {
        val s = state.value
        val localSpec = localModelManager.activeModelSpec()
        if (s.modelRunMode != ModelRunMode.CLOUD) {
            localModelsState.value.entries.firstOrNull { it.state == LocalModelInstallState.LOADING }?.let {
                return "${it.spec.displayName} · 正在加载，消息可先发送"
            }
        }
        return when (s.modelRunMode) {
            ModelRunMode.ON_DEVICE -> if (localSpec != null) "${localSpec.displayName} · 端侧已加载" else "端侧模式（未加载模型）"
            ModelRunMode.CLOUD -> (s.textModelProfiles.firstOrNull { it.id == s.activeTextModelId }?.name ?: "云端模型") + " · 云端"
            ModelRunMode.HYBRID -> if (localSpec != null) "${localSpec.displayName} · 混合优先端侧" else "混合模式（待加载端侧）"
        }
    }

    fun setModelRunMode(mode: ModelRunMode) {
        clearLightFocus()
        prefs.setModelRunMode(mode)
        mutable.update { it.copy(modelRunMode = mode) }
        if (foreground) restoreLocalModel()
    }

    fun setHybridAllowCloudFallback(allowed: Boolean) {
        prefs.setHybridAllowCloudFallback(allowed)
        mutable.update { it.copy(hybridAllowCloudFallback = allowed) }
    }

    fun setLocalModelUseMirror(useMirror: Boolean) {
        prefs.setLocalModelUseMirror(useMirror)
        mutable.update { it.copy(localModelUseMirror = useMirror) }
    }

    fun setLocalPartialGpu(enabled: Boolean) {
        prefs.setLocalPartialGpu(enabled)
        mutable.update { it.copy(localPartialGpu = enabled) }
        localModelsState.value.activeLoadedModelId?.let { loadLocalModel(it) }
    }

    fun setLocalModelUseGpu(useGpu: Boolean) {
        prefs.setLocalModelUseGpu(useGpu)
        mutable.update { it.copy(localModelUseGpu = useGpu) }
        val loadedId = localModelsState.value.activeLoadedModelId
        if (!loadedId.isNullOrBlank()) {
            loadLocalModel(loadedId)
        }
    }

    fun downloadLocalModel(modelId: String) {
        localModelManager.startDownload(modelId, useMirror = state.value.localModelUseMirror)
    }

    fun cancelLocalModelDownload(modelId: String) {
        localModelManager.cancelDownload(modelId)
    }

    fun loadLocalModel(modelId: String) {
        localPreparation?.cancel()
        localModelManager.cancelActiveInference()
        localOperations.enqueue {
            val res = loadLocalModelSafely(modelId)
            if (res.isSuccess) {
                prefs.setActiveLocalModelId(modelId)
            }
        }
    }

    fun unloadLocalModel() {
        localPreparation?.cancel()
        localOperations.enqueue {
            localPreparation?.cancel()
            prefs.setActiveLocalModelId(null)
            localModelManager.unloadModel()
        }
    }

    fun deleteLocalModel(modelId: String) {
        localPreparation?.cancel()
        localOperations.enqueue {
            localPreparation?.cancel()
            localModelManager.deleteModel(modelId)
            if (prefs.activeLocalModelId() == modelId) {
                prefs.setActiveLocalModelId(null)
            }
        }
    }

    fun importLocalModel(uri: Uri, displayName: String) {
        viewModelScope.launch {
            localModelManager.importLocalGguf(displayName) {
                getApplication<Application>().contentResolver.openInputStream(uri)
            }
        }
    }

    fun selectRoom(id: String) {
        clearLightFocus()
        clearLight()
        mutable.update { old ->
            val home = old.home.home ?: return@update old
            if (id.isNotEmpty() && home.rooms.none { it.id == id }) return@update old
            old.copy(home = old.home.copy(home = home.copy(selectedRoomId = id.ifEmpty { null })))
        }
    }

    private fun credentialStatus(result: ProviderSecretStore.ReadResult): V3CredentialStatus = when (result) {
        is ProviderSecretStore.ReadResult.Available -> V3CredentialStatus.SavedLocally
        ProviderSecretStore.ReadResult.Missing -> V3CredentialStatus.NotConfigured
        else -> V3CredentialStatus.Unavailable
    }

    private fun toUiState(snapshot: AqaraCatalogSnapshot): Pair<V3HomeUiState, Map<String, DeviceBinding>> {
        if (snapshot.homes.isEmpty()) return V3HomeUiState() to emptyMap()
        val home = snapshot.currentHome
        val bindings = mutableMapOf<String, DeviceBinding>()
        val customNames = prefs.customNames()
        val hiddenIds = prefs.hiddenIds()
        val savedOrder = prefs.deviceOrder().withIndex().associate { it.value to it.index }
        val devicesByRoom = snapshot.devices.groupBy { it.room?.id }
        val roomsWithUnassigned = snapshot.rooms + listOf(null).takeIf { null in devicesByRoom }.orEmpty()
        val rooms = roomsWithUnassigned.mapIndexed { roomIndex, room ->
            val roomName = room?.name ?: "未分配房间"
            val devices = devicesByRoom[room?.id].orEmpty().mapIndexedNotNull { i, device ->
                val stableId = "$roomName|${device.deviceName}|${device.endpointName}"
                if (stableId in hiddenIds) return@mapIndexedNotNull null
                val cardName = defaultCardName(device.endpointName, device.deviceName)
                val normType = device.deviceType.lowercase().filter(Char::isLetterOrDigit)
                val kind = when {
                    normType in setOf("airconditioner", "airconditioning", "ac") -> V3HomeDeviceKind.AirConditioner
                    normType in setOf("light", "lightstrip", "lighting") || cardName.contains("灯") -> V3HomeDeviceKind.Light
                    normType in setOf("switch", "wallswitch", "relay") || cardName.contains("开关") || device.deviceName.contains("开关") -> V3HomeDeviceKind.Switch
                    normType in setOf("windowcovering", "curtain", "blind") -> V3HomeDeviceKind.Curtain
                    normType in setOf("outlet", "plug", "socket") || cardName.contains("插座") || device.deviceName.contains("插座") -> V3HomeDeviceKind.Outlet
                    normType.contains("sensor") || normType.contains("cube") || normType.contains("motion") ||
                        normType.contains("contact") || normType.contains("door") ||
                        cardName.contains("传感器") || cardName.contains("魔方") ||
                        device.deviceName.contains("传感器") || device.deviceName.contains("魔方") -> V3HomeDeviceKind.Sensor
                    else -> V3HomeDeviceKind.Other
                }
                val isLight = kind == V3HomeDeviceKind.Light
                val switchable = kind == V3HomeDeviceKind.Light || kind == V3HomeDeviceKind.Switch || kind == V3HomeDeviceKind.Outlet
                val key = "room-$roomIndex-device-$i"
                bindings[key] = DeviceBinding(
                    key = key,
                    stableId = stableId,
                    catalogId = device.id,
                    deviceName = device.deviceName,
                    endpointName = device.endpointName,
                    deviceType = device.deviceType,
                    roomName = roomName,
                    kind = kind,
                    switchable = switchable,
                    isLight = isLight,
                )
                val statusObj = deviceStatusesByKey[key]
                val effectiveSwitchable = switchable || statusObj?.power != null
                V3HomeDevice(
                    id = key,
                    stableId = stableId,
                    originalName = cardName,
                    kind = kind,
                    name = customNames[stableId] ?: cardName,
                    power = statusObj?.power?.let { it == AqaraPower.ON },
                    brightnessPercent = statusObj?.brightnessPercent,
                    colorTempKelvin = statusObj?.colorTempKelvin,
                    busy = key in busyKeys,
                    canTogglePower = effectiveSwitchable,
                    canOpenControls = isLight,
                    status = statusObj?.summary ?: if (effectiveSwitchable) "点击开关" else "点击刷新状态",
                )
            }.sortedWith(compareBy<V3HomeDevice> { savedOrder[it.stableId] ?: Int.MAX_VALUE })
            V3HomeRoom(id = "room-$roomIndex", name = roomName, devices = devices)
        }
        return V3HomeUiState(home = V3HomeSummary(
            name = home?.name ?: "Aqara 当前家庭",
            onlineDeviceCount = rooms.sumOf { it.devices.size },
            rooms = rooms,
        )) to bindings
    }
}

private val usableVoiceCredentials = setOf(V3CredentialStatus.SavedLocally, V3CredentialStatus.Verified)

private fun V3LocalHomeState.activeTextCredential(): V3CredentialStatus {
    val id = activeTextModelId ?: return V3CredentialStatus.NotConfigured
    return textModelStatusById[id] ?: V3CredentialStatus.NotConfigured
}

private fun V3LocalHomeState.isWorkModelReady(localLoaded: Boolean): Boolean =
    ModelRunModePolicy.isTextModelReadyForMode(
        mode = modelRunMode,
        localModelLoaded = localLoaded,
        activeCloudStatus = activeTextCredential(),
        hasActiveCloudProfile = activeTextModelId != null && textModelProfiles.any { it.id == activeTextModelId },
        hybridAllowCloudFallback = hybridAllowCloudFallback,
    )

private fun V3LocalHomeState.voiceConfigured(microphoneGranted: Boolean, localLoaded: Boolean): Boolean {
    val realtime = voicePrefs.callProvider != VoiceCallProvider.PIPELINE
    val effectiveStt = when {
        realtime -> voiceModelBest
        voicePrefs.sttProvider == VoiceSttProvider.ON_DEVICE -> V3CredentialStatus.Verified
        else -> voiceStt
    }
    val effectiveTts = when {
        realtime || voicePrefs.ttsProvider == VoiceTtsProvider.MODELBEST -> voiceModelBest
        else -> voiceTts
    }
    return AppSessionReadiness.evaluateVoiceAssist(
        AppReadinessInput(
            microphoneGranted = microphoneGranted,
            voiceStt = effectiveStt,
            voiceTts = effectiveTts,
            activeTextModelStatus = AppSessionReadiness.activeTextStatus(activeTextModelId, textModelStatusById),
            hasActiveTextModel = activeTextModelId != null && textModelProfiles.any { it.id == activeTextModelId },
            isLocalModelActiveAndLoaded = realtime || isWorkModelReady(localLoaded),
        ),
    ).ready
}

private fun VoiceState.isVoiceRunning(): Boolean = when (this) {
    is VoiceState.Listening, is VoiceState.Resolving, is VoiceState.Speaking, is VoiceState.AwaitingDeviceResult -> true
    else -> false
}

class MainActivity : ComponentActivity() {
    private lateinit var model: V3LocalHomeModel
    private var microphoneGranted by mutableStateOf(false)
    private var assistVoiceLaunchCounter by mutableStateOf(0)

    companion object {
        const val EXTRA_LAUNCH_ASSIST_VOICE = "aqara.launch_assist_voice"
        const val EXTRA_PROACTIVE_EXECUTE_ID = "aqara.proactive_execute_id"
    }

    override fun onResume() {
        super.onResume()
        microphoneGranted = model.hasMicrophonePermission()
        model.setForeground(true)
        model.maybeAutoRefreshStatuses()
        model.refreshHomeLocation()
        model.reloadAmapKeyStatus()
        model.maybeCheckForUpdateOnForeground()
        model.resumeUpdateInstallAfterPermission()
        com.aqaraassistant.app.proactive.runtime.ProactiveRuntimeHooks.evaluateHabitWindow(this)
    }

    override fun onPause() {
        model.setForeground(false)
        super.onPause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_LAUNCH_ASSIST_VOICE, false)) {
            assistVoiceLaunchCounter++
        }
        intent.getStringExtra(EXTRA_PROACTIVE_EXECUTE_ID)?.let { model.executeProactiveRecommendation(it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        model = appHomeModel()
        if (intent?.getBooleanExtra(EXTRA_LAUNCH_ASSIST_VOICE, false) == true) {
            assistVoiceLaunchCounter++
        }
        intent?.getStringExtra(EXTRA_PROACTIVE_EXECUTE_ID)?.let { model.executeProactiveRecommendation(it) }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        setContent {
            val screen by model.state.collectAsState()
            val systemDark = isSystemInDarkTheme()
            val useDark = when (screen.voicePrefs.themeMode) {
                ThemePreference.System -> systemDark
                ThemePreference.Day -> false
                ThemePreference.Night -> true
            }
            val palette = if (useDark) V3GlassPalette.Night else V3GlassPalette.Day
            LaunchedEffect(useDark) {
                enableEdgeToEdge(
                    statusBarStyle = if (useDark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
                    navigationBarStyle = if (useDark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
                )
            }
            CompositionLocalProvider(LocalV3Glass provides palette) {
            MaterialTheme(colorScheme = if (useDark) darkColorScheme() else lightColorScheme()) {
                val voice by model.voiceState.collectAsState()
                val voiceVisible by model.voiceVisible.collectAsState()
                val voiceCallMode by model.voiceCallMode.collectAsState()
                val voiceUserCaption by model.voiceUserCaption.collectAsState()
                val voiceReplyCaption by model.voiceReplyCaption.collectAsState()
                val inputFinished by model.voiceInputFinished.collectAsState()
                val voicePreparing by model.voicePreparing.collectAsState()
                val holdActive by model.holdToTalkActive.collectAsState()
                val holdTranscript by model.holdToTalkTranscript.collectAsState()
                val chatMessages by model.chatMessages.collectAsState()
                val voiceActive = voiceVisible && voice.isVoiceRunning()
                val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
                    microphoneGranted = granted
                }
                val activity = LocalContext.current as ComponentActivity
                val homeLocation by model.homeLocation.collectAsState()
                var permissionRefreshBump by remember { mutableIntStateOf(0) }
                DisposableEffect(activity) {
                    val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                        if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                            permissionRefreshBump++
                        }
                    }
                    activity.lifecycle.addObserver(observer)
                    onDispose { activity.lifecycle.removeObserver(observer) }
                }
                val updateBannerVersion = remember(screen.pendingUpdate, screen.updateBannerDismissed) {
                    if (UpdateAvailability.shouldShowHomeBanner(
                            screen.pendingUpdate,
                            BuildConfig.VERSION_CODE,
                            screen.updateBannerDismissed,
                        )
                    ) {
                        screen.pendingUpdate?.version
                    } else {
                        null
                    }
                }
                val multiPermLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestMultiplePermissions(),
                ) {
                    permissionRefreshBump++
                    model.refreshHomeLocation(force = true)
                }
                val locationPermLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestMultiplePermissions(),
                ) {
                    model.refreshHomeLocation(force = true)
                }
                val light by model.lightState.collectAsState()
                val history by model.executionHistory.collectAsState()
                val sceneShape by model.sceneShapeStatus.collectAsState()
                val aiScenes by model.aiScenes.collectAsState()
                val aiAutomations by model.aiAutomations.collectAsState()
                val aiSceneFeedback by model.aiSceneFeedback.collectAsState()
                val automationEditorDraft by model.automationEditorDraft.collectAsState()
                val automationEditorIsEdit by model.automationEditorIsEdit.collectAsState()
                val memoryTriples by model.memoryTriples.collectAsState()
                val geofenceDefaults = remember { model.defaultGeofenceCoordinates() }
                val proactiveRecs by model.proactiveCards.collectAsState()
                val assistOverlayActive by model.assistOverlayActive.collectAsState()
                val homeBarActive by model.homeBarActive.collectAsState()
                val homeBarStatus by model.homeBarStatus.collectAsState()
                val homeBarTranscript by model.homeBarTranscript.collectAsState()
                val localModelsSnapshot by model.localModelsState.collectAsState()
                val localModelLoaded = localModelsSnapshot.activeLoadedModelId != null
                var destination by remember { mutableStateOf(V3Destination.Home) }
                LaunchedEffect(assistVoiceLaunchCounter) {
                    if (assistVoiceLaunchCounter > 0) {
                        destination = V3Destination.Assistant
                        if (screen.voiceConfigured(microphoneGranted, localModelLoaded) && microphoneGranted) {
                            model.enterVoiceCall(autoStart = true)
                        } else {
                            model.enterVoiceCall(autoStart = false)
                        }
                    }
                }
                var openedDevice by remember { mutableStateOf<String?>(null) }
                var openedScenes by remember { mutableStateOf(false) }
                val localAutomationRules by model.localAutomations.collectAsState()
                val phoneAutomationRules = remember(localAutomationRules) {
                    localAutomationRules.filter { rule ->
                        AutomationRuleCompat.resolvedConditions(rule).none {
                            it.kind == AutomationConditionKind.AQARA_SENSOR
                        }
                    }
                }
                val sensorAutomationRules = remember(localAutomationRules) {
                    localAutomationRules.filter { rule ->
                        AutomationRuleCompat.resolvedConditions(rule).any {
                            it.kind == AutomationConditionKind.AQARA_SENSOR
                        }
                    }
                }
                val phoneAutoDraft by model.phoneAutoDraft.collectAsState()
                val sensorAutoDraft by model.sensorAutoDraft.collectAsState()
                val phoneAutoBusyState by model.phoneAutoBusy.collectAsState()
                val sensorAutoBusyState by model.sensorAutoBusy.collectAsState()
                val aiSceneDraft by model.aiSceneDraft.collectAsState()
                val aiSceneBusyState by model.aiSceneBusy.collectAsState()
                var openHiddenInSettings by remember { mutableStateOf(false) }
                var renamingDevice by remember { mutableStateOf<V3HomeDevice?>(null) }
                var managingOtherDevice by remember { mutableStateOf<V3HomeDevice?>(null) }
                val pendingToolConfirmation by model.pendingToolConfirmation.collectAsState()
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
                        model.cancelAssistant()
                    }
                    openedDevice = null
                    openedScenes = false
                    openHiddenInSettings = false
                    destination = target
                    if (target == V3Destination.Home) {
                        model.maybeAutoRefreshStatuses()
                    }
                }

                pendingToolConfirmation?.let { confirm ->
                    AlertDialog(
                        onDismissRequest = model::rejectPendingToolConfirmation,
                        title = { Text("高风险操作确认") },
                        text = {
                            Column {
                                Text("操作：${confirm.summary}")
                                Spacer(Modifier.height(6.dp))
                                Text(confirm.reason, fontSize = 13.sp)
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = model::approvePendingToolConfirmation) {
                                Text("确认执行")
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = model::rejectPendingToolConfirmation) {
                                Text("取消")
                            }
                        },
                    )
                }

                renamingDevice?.let { target ->
                    var text by remember(target.stableId) { mutableStateOf(target.name) }
                    AlertDialog(
                        onDismissRequest = { renamingDevice = null },
                        title = { Text("修改设备名称") },
                        text = {
                            Column {
                                Text("原名：${target.originalName}")
                                Spacer(Modifier.height(8.dp))
                                OutlinedTextField(
                                    value = text,
                                    onValueChange = { text = it },
                                    label = { Text("自定义名称（留空恢复默认）") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                model.renameDevice(target.stableId, text)
                                renamingDevice = null
                            }) { Text("保存") }
                        },
                        dismissButton = {
                            TextButton(onClick = { renamingDevice = null }) { Text("取消") }
                        },
                    )
                }

                managingOtherDevice?.let { target ->
                    AlertDialog(
                        onDismissRequest = { managingOtherDevice = null },
                        title = { Text(target.name) },
                        text = { Text("可以自定义该设备块的名称，或在首页隐藏它（随时可在「我的 → 家庭连接」恢复）。") },
                        confirmButton = {
                            TextButton(onClick = {
                                managingOtherDevice = null
                                renamingDevice = target
                            }) { Text("修改名称") }
                        },
                        dismissButton = {
                            TextButton(onClick = {
                                model.hideDevice(target.stableId, target.name)
                                managingOtherDevice = null
                            }) { Text("隐藏设备块") }
                        },
                    )
                }

                val selectedDevice = screen.home.home?.rooms?.flatMap { room ->
                    room.devices.map { room.name to it }
                }?.singleOrNull { it.second.id == openedDevice }

                BackHandler(enabled = automationEditorDraft != null) {
                    model.dismissAutomationEditor()
                }
                BackHandler(enabled = automationEditorDraft == null && (openedScenes || openedDevice != null || destination != V3Destination.Home)) {
                    if (voiceCallMode && destination == V3Destination.Assistant) {
                        model.exitVoiceCall()
                    } else {
                        navigate(V3Destination.Home)
                    }
                }
                val backdrop = painterResource(R.drawable.v3_room)
                when {
                    openedScenes -> V3SceneScreen(
                        state = sceneShape,
                        onBack = { model.closeSceneShape(); openedScenes = false },
                        onSelectDestination = navigate,
                        canLoad = screen.aqara == V3CredentialStatus.Verified && screen.home.home != null,
                        onLoad = model::loadScenes,
                        onRunScene = model::runScene,
                        aiScenes = aiScenes,
                        legacyAiAutomations = aiAutomations,
                        phoneAutomations = phoneAutomationRules,
                        sensorAutomations = sensorAutomationRules,
                        memoryTriples = memoryTriples,
                        aiFeedback = aiSceneFeedback,
                        onRunAiScene = model::runAiScene,
                        onDeleteAiScene = model::deleteAiScene,
                        onToggleLegacyAutomation = model::toggleAutomation,
                        onRunLegacyAutomationNow = model::runAutomationNow,
                        onDeleteLegacyAutomation = model::deleteAutomation,
                        onTogglePhoneAutomation = model::toggleLocalAutomation,
                        onDeletePhoneAutomation = model::deleteLocalAutomation,
                        onRunPhoneAutomationNow = model::runLocalAutomationNow,
                        onToggleSensorAutomation = model::toggleLocalAutomation,
                        onDeleteSensorAutomation = model::deleteLocalAutomation,
                        onRunSensorAutomationNow = model::runLocalAutomationNow,
                        onAddMemoryTriple = model::addMemoryTriple,
                        onUpdateMemoryTriple = model::updateMemoryTriple,
                        onDeleteMemoryTriple = model::deleteMemoryTriple,
                        onClearMemoryGraph = model::clearMemoryGraph,
                        aiSceneBusy = aiSceneBusyState,
                        aiSceneDraft = aiSceneDraft,
                        onDismissAiSceneDraft = model::dismissAiSceneDraft,
                        onConfirmAiSceneDraft = model::confirmAiSceneDraft,
                        onGenerateAiScene = model::generateAiSceneFromText,
                        phoneAutoBusy = phoneAutoBusyState,
                        phoneAutoDraft = phoneAutoDraft,
                        onDismissPhoneAutoDraft = model::dismissPhoneAutoDraft,
                        onConfirmPhoneAutoDraft = model::confirmPhoneAutoDraft,
                        onGeneratePhoneAutomation = model::generatePhoneAutomationFromText,
                        sensorAutoBusy = sensorAutoBusyState,
                        sensorAutoDraft = sensorAutoDraft,
                        onDismissSensorAutoDraft = model::dismissSensorAutoDraft,
                        onConfirmSensorAutoDraft = model::confirmSensorAutoDraft,
                        onGenerateSensorAutomation = model::generateSensorAutomationFromText,
                        onManualCreatePhoneAutomation = model::openManualPhoneAutomationEditor,
                        onManualCreateSensorAutomation = model::openManualSensorAutomationEditor,
                        onEditLocalAutomation = model::editLocalAutomation,
                    )
                    destination == V3Destination.Profile -> V3SettingsScreen(
                        uiState = V3SettingsUiState(
                            homeLabel = screen.home.home?.name,
                            aqara = screen.aqara,
                            textModelProfiles = screen.textModelProfiles,
                            activeTextModelId = screen.activeTextModelId,
                            textModelStatusById = screen.textModelStatusById,
                            appLanguage = screen.appLanguage,
                            autoUpdateEnabled = screen.autoUpdateEnabled,
                            updateManifestUrl = screen.updateManifestUrl,
                            updateMessage = screen.updateMessage,
                            versionName = BuildConfig.VERSION_NAME,
                            versionCode = BuildConfig.VERSION_CODE,
                            voiceStt = screen.voiceStt,
                            voiceTts = screen.voiceTts,
                            voiceModelBest = screen.voiceModelBest,
                            voicePrefs = screen.voicePrefs,
                            modelBestRealtimeModels = screen.modelBestRealtimeModels,
                            modelBestModelsHint = screen.modelBestModelsHint,
                            modelBestModelsBusy = screen.modelBestModelsBusy,
                            voiceTestHint = screen.voiceTestHint,
                            hiddenDevices = screen.hiddenDevices,
                            memoryTriples = memoryTriples,
                            aqaraConnectionHint = screen.connectionHint,
                            aqaraBusy = screen.loading || screen.savingAqara,
                            aqaraHomeChoices = screen.aqaraHomeChoices,
                            manualExecutionEntries = history.entries,
                            amapWebKeyConfigured = screen.amapWebKeyConfigured,
                            proactivePrefs = screen.proactivePrefs,
                            customMcpServers = screen.customMcpServers,
                            customMcpBusyId = screen.customMcpBusyId,
                            customMcpMessages = screen.customMcpMessages,
                            customMcpDiscovered = screen.customMcpDiscovered,
                            customMcpSecretConfigured = screen.customMcpSecretConfigured,
                            pendingUpdate = screen.pendingUpdate,
                            modelRunMode = screen.modelRunMode,
                            hybridAllowCloudFallback = screen.hybridAllowCloudFallback,
                            localModelUseMirror = screen.localModelUseMirror,
                            localPartialGpu = screen.localPartialGpu,
                            localModelUseGpu = screen.localModelUseGpu,
                            localModelsSnapshot = localModelsSnapshot,
                        ),
                        onSelectDestination = navigate,
                        onSaveAqara = model::saveAqara,
                        onRemoveAqara = model::removeAqara,
                        onSaveTextModelProfile = model::saveTextModelProfile,
                        onRemoveTextModelProfile = model::removeTextModelProfile,
                        onClearTextModelApiKey = model::clearTextModelApiKey,
                        onSetActiveTextModel = model::setActiveTextModel,
                        onTestTextModel = model::testTextModelConnection,
                        onCheckForUpdate = model::checkForUpdate,
                        onInstallPendingUpdate = model::openUpdateConfirmFlow,
                        onToggleAutoUpdate = model::setAutoUpdateEnabled,
                        onSetUpdateManifestUrl = model::setUpdateManifestUrl,
                        onSelectAppLanguage = model::selectAppLanguage,
                        onPermissionAction = { kind ->
                            model.handlePermissionRow(activity, kind) { multiPermLauncher.launch(it) }
                        },
                        onSaveAmapWebKey = model::saveAmapWebKey,
                        onRemoveAmapWebKey = model::removeAmapWebKey,
                        onSaveVoiceStt = model::saveVoiceStt,
                        onRemoveVoiceStt = model::removeVoiceStt,
                        onSaveVoiceTts = model::saveVoiceTts,
                        onRemoveVoiceTts = model::removeVoiceTts,
                        onSaveVoiceModelBest = model::saveVoiceModelBest,
                        onRemoveVoiceModelBest = model::removeVoiceModelBest,
                        onCycleVoiceSttProvider = model::cycleVoiceSttProvider,
                        onCycleVoiceTtsProvider = model::cycleVoiceTtsProvider,
                        onCycleVoiceCallProvider = model::cycleVoiceCallProvider,
                        onCycleModelBestTtsStyle = model::cycleModelBestTtsStyle,
                        onRefreshModelBestModels = { model.refreshModelBestModels(silent = false) },
                        onSaveModelBestRealtimeModelId = model::setModelBestRealtimeModelId,
                        onChooseAqaraHome = model::selectAqaraHome,
                        onTestAqara = if (screen.loading) null else model::refreshAqara,
                        onUnhideDevice = model::unhideDevice,
                        onSelectSpeaker = model::selectVoiceSpeaker,
                        onToggleContinuousCall = model::setContinuousCall,
                        onToggleAutoSpeak = model::setAutoSpeak,
                        onToggleAllowInterrupt = model::setAllowInterrupt,
                        onCycleListenIdleTimeout = model::cycleListenIdleTimeoutSeconds,
                        onToggleProactiveIntelligence = model::setProactiveIntelligenceEnabled,
                        onClearProactiveHistory = model::clearProactiveOperationHistory,
                        permissionRefreshSeed = permissionRefreshBump,
                        onSelectThemeMode = model::setThemeMode,
                        onAddMemoryTriple = model::addMemoryTriple,
                        onUpdateMemoryTriple = model::updateMemoryTriple,
                        onDeleteMemoryTriple = model::deleteMemoryTriple,
                        onClearMemoryGraph = model::clearMemoryGraph,
                        onTestVoicePlayback = model::testVoicePlayback,
                        initialOpenHomeConnection = openHiddenInSettings,
                        onSaveCustomMcpServer = model::saveCustomMcpServer,
                        onRemoveCustomMcpServer = model::removeCustomMcpServer,
                        onTestCustomMcpServer = model::testCustomMcpServer,
                        onToggleCustomMcpServer = model::setCustomMcpServerEnabled,
                        onToggleCustomMcpTool = model::setCustomMcpToolEnabled,
                        onAddCustomMcpExaPreset = model::addCustomMcpExaPreset,
                        onSetModelRunMode = model::setModelRunMode,
                        onToggleHybridCloudFallback = model::setHybridAllowCloudFallback,
                        onToggleLocalModelMirror = model::setLocalModelUseMirror,
                        onTuneLocalCpu = { model.prepareLocal(force = true) },
                        onPartialGpu = model::setLocalPartialGpu,
                        onToggleLocalModelUseGpu = model::setLocalModelUseGpu,
                        onDownloadLocalModel = model::downloadLocalModel,
                        onCancelLocalModelDownload = model::cancelLocalModelDownload,
                        onLoadLocalModel = model::loadLocalModel,
                        onUnloadLocalModel = model::unloadLocalModel,
                        onDeleteLocalModel = model::deleteLocalModel,
                        onImportLocalModel = model::importLocalModel,
                    )
                    destination == V3Destination.Assistant -> {
                        val voicePresentation = if (voiceCallMode && voiceVisible) {
                            voiceCallPresentation(voice)
                        } else {
                            null
                        }
                        V3AssistantScreen(
                        state = V3AssistantUiState(
                            mode = if (!voiceVisible) screen.assistantMode else when (voice) {
                                is VoiceState.Listening -> if (inputFinished) V3AssistantMode.Processing else V3AssistantMode.Listening
                                is VoiceState.Resolving, is VoiceState.AwaitingDeviceResult -> V3AssistantMode.Processing
                                is VoiceState.Speaking -> V3AssistantMode.Speaking
                                is VoiceState.Failed -> {
                                    val failedVoice = voice as VoiceState.Failed
                                    val isExternalRealtime = screen.voicePrefs.callProvider != VoiceCallProvider.PIPELINE
                                    val useError = isExternalRealtime || voicePresentation?.useErrorOrb == true
                                    if (useError) {
                                        V3AssistantMode.Error
                                    } else {
                                        when (failedVoice.phase) {
                                            VoiceState.Phase.RECOGNITION -> V3AssistantMode.Listening
                                            VoiceState.Phase.RESOLUTION -> V3AssistantMode.Processing
                                            VoiceState.Phase.PLAYBACK -> V3AssistantMode.Speaking
                                        }
                                    }
                                }
                                else -> V3AssistantMode.Idle
                            },
                            connectionLabel = run {
                                if (voiceCallMode) {
                                    val voiceBadge = when (screen.voicePrefs.callProvider) {
                                        VoiceCallProvider.MODELBEST_REALTIME_O5 -> "面壁 MiniCPM-o 5 实时通话"
                                        VoiceCallProvider.MODELBEST_REALTIME_O45 -> "面壁 MiniCPM-o 4.5 实时通话"
                                        VoiceCallProvider.PIPELINE -> if (screen.voicePrefs.ttsProvider == VoiceTtsProvider.MODELBEST) {
                                            "面壁语音 · ${model.currentModelBadgeLabel()}"
                                        } else {
                                            "豆包实时语音 · ${model.currentModelBadgeLabel()}"
                                        }
                                    }
                                    voiceBadge + if (screen.aqara == V3CredentialStatus.Verified) " · Aqara MCP 已接入" else ""
                                } else {
                                    model.currentModelBadgeLabel()
                                }
                            },
                            headline = if (voiceCallMode) null else "智能助手",
                            detail = if (voiceCallMode) voiceReplyCaption else screen.assistantText,
                            voiceUserCaption = if (voiceCallMode) {
                                (voice as? VoiceState.Listening)?.interim?.takeIf { it.isNotBlank() } ?: voiceUserCaption
                            } else null,
                            voiceReplyCaption = if (voiceCallMode) voiceReplyCaption else null,
                            statusLabel = if (voicePreparing) {
                                "正在核对本机语音配置…"
                            } else if (voiceCallMode) {
                                voiceStatusForDisplay(voice, inputFinished)
                            } else {
                                screen.assistantHint
                            },
                            voiceEnabled = !voicePreparing && screen.voiceConfigured(microphoneGranted, localModelLoaded) &&
                                (voiceCallMode || screen.assistantMode != V3AssistantMode.Processing),
                            microphonePermissionGranted = microphoneGranted,
                            voiceSessionActive = voiceActive,
                            voiceCallMode = voiceCallMode,
                            voiceEndLabel = if (voice is VoiceState.Listening && !inputFinished) "发给AI" else "打断",
                            textEntryEnabled = !voiceActive && !voicePreparing &&
                                screen.assistantMode != V3AssistantMode.Processing &&
                                screen.isWorkModelReady(localModelLoaded || localModelsSnapshot.entries.any {
                                    it.state == LocalModelInstallState.LOADING
                                }),
                            holdToTalkActive = holdActive,
                            holdToTalkTranscript = holdTranscript,
                            messages = chatMessages,
                            voiceCallStatusLine = if (voiceCallMode && voice is VoiceState.Failed &&
                                screen.voicePrefs.callProvider != VoiceCallProvider.PIPELINE
                            ) {
                                "面壁实时通话连接失败"
                            } else {
                                voicePresentation?.statusLine
                            },
                            voiceShowReconnect = voicePresentation?.showReconnectChip == true ||
                                (voice is VoiceState.Failed && screen.voicePrefs.callProvider != VoiceCallProvider.PIPELINE),
                            voiceMcpOnline = screen.aqara == V3CredentialStatus.Verified,
                            voiceModelChip = model.currentModelBadgeLabel(),
                        ),
                        roomBackdrop = backdrop,
                        orb = painterResource(R.drawable.v3_orb),
                        onStartVoice = { model.enterVoiceCall(autoStart = true) },
                        onRequestMicrophonePermission = { permission.launch(Manifest.permission.RECORD_AUDIO) },
                        onEndVoice = model::finishOrInterruptVoice,
                        onSetMuted = { if (it) model.exitVoiceCall() },
                        onInterruptVoice = model::interruptVoice,
                        onSendMessage = model::sendText,
                        onStartHoldToTalk = model::startHoldToTalk,
                        onReleaseHoldToTalk = model::releaseHoldToTalk,
                        onClearChat = model::clearChat,
                        onSelectDestination = navigate,
                        onExitVoiceCall = model::exitVoiceCall,
                        onOpenTextEntry = {
                            model.exitVoiceCall()
                        },
                    )
                    }
                    selectedDevice?.second?.kind == V3HomeDeviceKind.Light -> {
                        val device = selectedDevice.second
                        val key = device.id
                        val st = light?.takeIf { it.key == key }
                        val powerOn = st?.power?.let { it == AqaraPower.ON } ?: device.power
                        V3LightPowerPanel(
                            background = backdrop,
                            name = device.name,
                            room = selectedDevice.first,
                            reading = st?.power?.reading ?: if (powerOn == true) "已开启" else if (powerOn == false) "已关闭" else "实时状态未知",
                            hint = st?.hint,
                            action = when (powerOn) {
                                true -> "点击关灯"
                                false -> "点击开灯"
                                null -> "读取实时状态"
                            },
                            onAction = {
                                if (st?.ready == true) model.toggleOpenedLightPower(key)
                                else model.openLight(key)
                            },
                            onBack = { model.clearLight(); openedDevice = null },
                            onNavigate = navigate,
                            powerOn = powerOn,
                            brightnessPercent = st?.brightnessPercent ?: device.brightnessPercent,
                            colorTempKelvin = st?.colorTempKelvin ?: device.colorTempKelvin,
                            busy = st?.busy == true,
                            onSetBrightness = if (st?.ready == true) { pct -> model.setOpenedLightBrightness(key, pct) } else null,
                            onSetColorTemp = if (st?.ready == true) { k -> model.setOpenedLightColorTemp(key, k) } else null,
                            onSetColor = if (st?.ready == true) { hex, name -> model.setOpenedLightColor(key, hex, name) } else null,
                            onRename = { renamingDevice = device },
                            onHide = {
                                model.clearLight()
                                openedDevice = null
                                model.hideDevice(device.stableId, device.name)
                            },
                        )
                    }
                    else -> V3HomeScreen(
                        uiState = screen.home,
                        toggleThumb = thumb,
                        onSelectRoom = model::selectRoom,
                        onToggleDevice = { key, _ -> model.tapDeviceCard(key) },
                        onSelectDestination = navigate,
                        onOpenVoiceCall = {
                            if (!microphoneGranted) {
                                permission.launch(Manifest.permission.RECORD_AUDIO)
                            } else {
                                model.tapHomeGeminiBar()
                            }
                        },
                        onPhoneCallClick = {
                            if (!microphoneGranted) {
                                permission.launch(Manifest.permission.RECORD_AUDIO)
                            } else {
                                destination = V3Destination.Assistant
                                model.enterVoiceCall(autoStart = true)
                            }
                        },
                        onStartHomeHoldToTalk = {
                            if (!microphoneGranted) {
                                permission.launch(Manifest.permission.RECORD_AUDIO)
                            } else {
                                model.startHomeHoldToTalk()
                            }
                        },
                        onReleaseHomeHoldToTalk = model::releaseHomeHoldToTalk,
                        homeVoiceActive = homeBarActive && !assistOverlayActive,
                        homeVoiceStatus = homeBarStatus,
                        homeVoiceTranscript = homeBarTranscript,
                        onOpenScenes = {
                            model.clearLight()
                            openedDevice = null
                            openedScenes = true
                            model.loadScenes()
                        },
                        onOpenDevice = { key -> model.tapDeviceCard(key) },
                        onLongPressDevice = { key ->
                            val target = screen.home.home?.rooms?.flatMap { it.devices }?.singleOrNull { it.id == key }
                            if (target?.kind == V3HomeDeviceKind.Light) {
                                openedDevice = key
                                model.openLight(key)
                            } else if (target != null) {
                                managingOtherDevice = target
                            }
                        },
                        hiddenDeviceCount = screen.hiddenDevices.size,
                        homeLocation = homeLocation,
                        onHomeLocationClick = {
                            when (homeLocation) {
                                HomeLocationChip.Unauthorized -> locationPermLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                        Manifest.permission.ACCESS_COARSE_LOCATION,
                                    ),
                                )
                                else -> model.refreshHomeLocation(force = true)
                            }
                        },
                        onOpenHiddenDevices = {
                            openHiddenInSettings = true
                            destination = V3Destination.Profile
                        },
                        onReorderDevices = model::reorderDevices,
                        proactiveCards = proactiveRecs,
                        onProactiveExecute = model::executeProactiveRecommendation,
                        onProactiveIgnore = model::ignoreProactiveRecommendation,
                        onProactiveNever = model::blockProactiveRecommendation,
                        onProactiveToAutomation = model::convertProactiveToAutomation,
                        updateBannerVersion = updateBannerVersion,
                        onUpdateBannerOpen = model::openUpdateConfirmFlow,
                        onUpdateBannerDismiss = model::dismissUpdateBannerForSession,
                    )
                }
                automationEditorDraft?.let { editorDraft ->
                    V3AutomationEditorHost(
                        draft = editorDraft,
                        highContrast = false,
                        callbacks = AutomationEditorCallbacks(
                            onClose = model::dismissAutomationEditor,
                            onSave = model::saveAutomationEditorDraft,
                            onTrial = model::trialAutomationEditorDraft,
                            onRequestCurrentLocation = model::requestEditorCurrentLocation,
                            defaultLat = geofenceDefaults?.first,
                            defaultLon = geofenceDefaults?.second,
                            devices = model.deviceResolveHintsForEditor(),
                            scenes = model.automationSceneCatalog(),
                            isEdit = automationEditorIsEdit,
                        ),
                        onDraftChange = model::updateAutomationEditorDraft,
                    )
                }
                AppUpdateFlowOverlay(
                    flow = screen.updateFlow,
                    updateMessage = screen.updateMessage,
                    onDismissConfirm = model::dismissUpdateFlowUi,
                    onDismissLater = model::dismissUpdateFlowAndBanner,
                    onStartDownload = model::startPendingUpdateDownload,
                    onCancelDownload = model::cancelUpdateDownload,
                    onOpenBrowserDownload = model::openApkDownloadInBrowser,
                    onRetryDownload = model::startPendingUpdateDownload,
                    onDismissFailed = model::dismissUpdateFlowUi,
                    onOpenInstallPermissionSettings = model::openUpdateInstallPermissionSettings,
                    onDismissPermissionPrompt = model::dismissUpdateFlowUi,
                )
            }
            }
        }
    }
}
