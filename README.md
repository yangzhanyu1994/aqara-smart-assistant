# Aqara 智慧助手（Aqara Smart Assistant）

> 基于 **MiniCPM 端侧大模型 + 多云端模型 API + 面壁 ModelBest / 豆包多引擎实时语音 + MCP（Model Context Protocol）** 构建的 Android 端云协同 AI 智能家居 Host。  
> **最新正式版**：`v1.1.9`（`versionCode = 22`） · **系统要求**：Android 13+（`minSdk 33` / `targetSdk 35`） · **技术栈**：Kotlin + Jetpack Compose + C++17 JNI（`llama.cpp`）

---

## 1. 产品简介

**Aqara 智慧助手** 是一款面向真实智能家居控制场景打造的 **Android 原生端云双引擎 AI Host**，聚焦解决传统语音助手和纯云端 Agent 在智能家居场景中的四大痛点：

1. **端侧离线与隐私可控**：内置基于 `llama.cpp`（`b13043`）与 OpenBMB MiniCPM 系列的端侧推理引擎，核心设备状态与日常控灯指令可在手机本地完成推理与决策，不强制依赖云端 API。
2. **多引擎实时语音与双工控家**：完整打通 **豆包流式 ASR/TTS**、**面壁 ModelBest（`VoxCPM2` SSE TTS + `MiniCPM-o 5` FC 双工 / `MiniCPM-o-4.5` 实时通话 + `ModelBestRealtimeStt` 纯转写）** 与 **手机系统语音识别（离线优先自动回退）**，支持按下说话、连续语音通话与系统级悬浮交互。
3. **真实执行零幻觉**：打通「大模型调用 → MCP 执行 → 设备状态有界回读核查」，严禁模型在未调用工具或控制失败时谎称「已打开/已调节」。
4. **移动旗舰级性能与开放生态**：原生基于官方 MCP Kotlin SDK 接入 **Aqara 官方 MCP** 及自定义**第三方 MCP Server** 与 **Agent Skills**；针对骁龙旗舰平台深度优化（Arm KleidiAI 微内核、大核线程池空闲暂停、1-token 加载自检与三层自动降级、冷启动崩溃哨兵熔断）。

- **视觉设计基准**：[Figma V3 设计稿](https://www.figma.com/design/ZJfo7MB0IOY42a994XyWhP?node-id=12-102)（烟灰玻璃质感、沉浸式空间卡片、立体设备材质与 AGSL 动态流光）。

---

## 2. 系统技术架构

### 2.1 分层闭环系统架构图

```mermaid
flowchart TB
    U["交互入口层：V3 主界面与语音栏 · 双向语音通话 · Mika 系统悬浮白卡（AssistActivity）"] --> VR["语音多引擎路由层：STT 三选一 · TTS 双引擎 · 实时通话三模式 · /v1/models 模型探测"]
    U --> MR{"ModelRunModePolicy 端云路由（端侧 / 云端 / 智能混合）"}
    VR -->|"标准对话管线 / 按下说话转写"| MR
    VR -->|"ModelBest MiniCPM-o 5 FC 双工实时直连"| S

    MR -->|"ON_DEVICE / HYBRID 端侧"| L["LocalMiniCpmGateway -> NativeLlamaEngine -> libminicpm_llama.so（llama.cpp b13043）"]
    MR -->|"CLOUD / 授权回退云端"| C["多云端模型网关（DeepSeek / OpenAI 兼容 / Anthropic / Gemini）"]

    L --> A["SmartHomeAgentOrchestrator + ToolSelector（端侧裁剪 <=8 工具 / 轮次与防重入）"]
    C --> A
    A --> S["安全准入与校验中枢（11 只读 + 4 标准写白名单 · 参数校验 · 密钥脱敏）"]

    S -->|"只读 / 合法标准写"| M["Aqara 官方 MCP（0.10.0） · 自定义第三方 MCP · 本地只读工具（时间 / 日历 / 定位 / 日志）"]
    S -->|"门锁 / 安防 / 固件升级 / 切家庭"| CF["UI 高风险人工二次确认弹窗"]
    S -->|"未知工具 / 越界参数 / 陌生设备 ID"| DN["默认拒绝拦截（UNKNOWN_DENIED）"]

    M --> V["AqaraDeviceController 写后有界回读核查（防虚报）"]
    V --> AT["本地自动化（围栏 / Wi-Fi / 蓝牙 / 定时 / 传感器） · 主动推荐与记忆图谱"]
    V --> VO["语音输出引擎（VoxCPM2 SSE TTS / 豆包流式 TTS -> AndroidPcmPlayback 24kHz）"]
```

### 2.2 语音多引擎交互架构图

```mermaid
flowchart LR
    MIC["AndroidPcmMicrophone（16 kHz Mono Int16 PCM）"] --> STT{"STT 三选一（按下说话 / 语音栏 / 管线通话）"}
    STT -->|"DOUBAO"| D_ASR["DoubaoRealtimeAsr（WebSocket 二进制帧）"]
    STT -->|"MODELBEST"| M_STT["ModelBestRealtimeStt（Realtime + generate_audio=false 逐字转写）"]
    STT -->|"ON_DEVICE"| S_STT["OnDeviceSpeechInput（端侧离线优先，自动回退系统 RecognitionService）"]

    MIC --> CALL{"实时通话模式（VoiceCallProvider）"}
    CALL -->|"PIPELINE 标准管线"| ORCH["STT -> 工作模型 -> Aqara MCP -> TTS"]
    CALL -->|"MODELBEST_REALTIME_O5"| O5["ModelBestRealtimeClient（FC 双工 v5 · 1s Unit · system.tools 直调 MCP）"]
    CALL -->|"MODELBEST_REALTIME_O45"| O45["ModelBestRealtimeClient（o4.5 端到端语音双工 + force_listen 打断）"]

    CAT["ModelBestModelCatalog（GET /v1/models 自动发现与防 404 匹配）"] -.-> O5
    CAT -.-> O45
    CAT -.-> M_STT

    ORCH --> TTS{"TTS 双引擎（StreamingTts）"}
    TTS -->|"MODELBEST"| M_TTS["ModelBestStreamingTts（POST /v1/audio/speech VoxCPM2 SSE + 风格前缀）"]
    TTS -->|"DOUBAO"| D_TTS["DoubaoStreamingTts（豆包流式 SSE TTS）"]

    O5 --> CODEC["ModelBestAudioCodec（WAV/Float32 解码重采样 -> 24 kHz Int16 PCM）"]
    O45 --> CODEC
    M_TTS --> CODEC
    D_TTS --> PLAY["AndroidPcmPlayback（AudioTrack 24 kHz 连续流式播报）"]
    CODEC --> PLAY
```

### 2.3 9 模块 Monorepo 结构

| 模块 | 职责定位 | 核心实现与能力 |
| --- | --- | --- |
| `:app` | 主应用宿主与 UI 编排 | `MainActivity`、V3 主页/助手/设置/场景界面、Mika 式系统悬浮窗（`AssistActivity`）、`OnDeviceSpeechInput`/`OnDeviceSpeechCollector`、本地自动化后台服务、主动推荐引擎、应用内更新 |
| `:designsystem` | V3 视觉组件库 | `V3Glass` 烟灰玻璃、AGSL `V3Orb` 动态流光、`V3BottomNavigation` |
| `:core:host` | 领域契约与宿主基座 | 通用智能家居模型、Provider 作用域设备抽象与核心接口 |
| `:core:local-llm` | 端侧推理与模型管理 | `NativeLlamaEngine`、`minicpm_jni.cpp`、`LocalModelManager`、`LocalMiniCpmGateway`、GGUF 下载镜像/校验与安全导入 |
| `:core:llm` | 统一大模型网关契约 | `LlmGateway`、`LlmCapabilities`、多云端统一流式事件与脱敏 `LlmException` 体系 |
| `:core:agent` | 智能体编排与意图裁剪 | `SmartHomeAgentOrchestrator`、`ToolSelector`（针对 1B/2B 小模型将工具数裁剪至 `<=8`） |
| `:core:mcp` | MCP 协议运行时与校验 | 基于官方 MCP Kotlin SDK（`0.10.0`）的 Streamable HTTP 客户端、`McpArgumentValidator`、`McpToolPayloadInspector` |
| `:core:skills` | 声明式 Agent Skills 运行时 | 解析 `SKILL.md` 元数据、不可信数据隔离与受控资源加载 |
| `:core:voice` | 多引擎实时语音与编解码 | `ModelBestRealtimeClient`、`ModelBestStreamingTts`、`ModelBestRealtimeStt`、`ModelBestModelCatalog`、`ModelBestAudioCodec`、豆包 ASR/TTS、`VoiceHost` |

---

## 3. 技术路线与演进

### 3.1 阶段演进技术路线图

```mermaid
flowchart LR
    P1["阶段一 v1.0.x：零信任 MCP 基座 · 多云端网关 · 豆包 ASR/TTS · Mika 悬浮窗 · 本地自动化"] --> P2["阶段二 v1.1.0-v1.1.7：llama.cpp b13043 端侧引擎 · Arm KleidiAI · 三层自愈降级 · 崩溃哨兵（W25 实机可用）"]
    P2 --> P3["阶段三 v1.1.8-v1.1.9：面壁 VoxCPM2 TTS · MiniCPM-o 5/4.5 双工控家 · ModelBest STT · /v1/models 探测 · 系统语音兼容"]
    P3 --> P4["阶段四 后续规划：端侧多模态/音频原生融合 · 更多开放 MCP 生态 · 真机量化性能基准闭环"]
```

### 3.2 端云协同与端侧推理路线
- **原生引擎封装**：基于 C++17 JNI 编译 `ggml-org/llama.cpp`（Tag `b13043`）为 `libminicpm_llama.so`（支持 `arm64-v8a` 与 `x86_64`）。
- **权重完全外置**：APK 安装包内不内嵌任何 `.gguf` 模型权重，支持一键下载（国内高速镜像 `hf-mirror` / HuggingFace 官方源，带断点临时文件与 `GGUF` 魔数 + `SHA-256` 校验）或通过系统 SAF 导入本地 `.gguf` 模型。
- **预置端侧模型矩阵**：
  - `MiniCPM5-2B (Q4_K_M)`（推荐主推文本 Agent 模型，约 1.49 GB）
  - `MiniCPM5-1B (Q4_K_M)`（轻量快速响应档，约 656 MB）
  - `MiniCPM-V-4.7-1B (Q4_K_M)`（轻量化高速模型，适配 Qwen3.5 XML 工具调用与对话）
- **三模式策略路由**：通过 `ModelRunModePolicy` 明确区分 **端侧（`ON_DEVICE`，禁隐式云端回退）**、**云端（`CLOUD`）** 与 **智能混合（`HYBRID`，端侧优先）**。

### 3.3 旗舰移动端性能与可靠性工程
- **CPU 指令集与微内核加速**：`arm64-v8a` 启用 `-march=armv8.2-a+dotprod+fp16+i8mm`、`GGML_CPU_KLEIDIAI=ON`（`Q4_K` / `Q4_0` / `Q8_0` 矩阵微内核）、`GGML_CPU_REPACK=ON`、Flash Attention 与 Prefix KV Cache 公共前缀复用。
- **零阻塞流式传输**：Kotlin 侧采用 `Channel(Channel.UNLIMITED)` 解耦 C++ Token 回调与 Compose UI 消费，UTF-8 字节层边界拼接避免多字节中文乱码，C++ 侧内置 `has_repetition_loop` 周期重复熔断与结构化标签输出过滤。
- **异构大核调度与功耗治理**：自动读取 `/sys/devices/system/cpu` 探测大核集群（避开小核拖慢屏障同步），推理完成后通过 RAII `ThreadpoolPauseGuard` 立即暂停线程池（空闲 0 CPU 占用，防后台被系统查杀）。
- **彻底隔离与三层自愈降级**：
  - 默认采用 **纯 CPU 大核 + Arm KleidiAI**，显式传入 `kCpuOnlyDevices = { nullptr }` 并关闭 `offload_kqv` / `op_offload`，彻底隔离 Vulkan；同时保留 **Vulkan GPU（Adreno）** 为实验性手动开关。
  - 每次模型加载后在 C++ 层立即执行 **`probe_context_decode()` 1-token 冒烟自检**，按三层自动降级：**Vulkan GPU 异常 → 纯 CPU → `Q8_0` KV 异常 → `F16` KV → 自定义大核线程池异常 → 默认调度**。
  - 应用层配备同步落盘的**冷启动崩溃哨兵**与 **1.2s 延迟安全自恢复机制**，防止原生崩溃陷入闪退死循环，并在加载前主动中止在途推理避免互斥锁死锁。

### 3.4 多引擎语音与全双工实时交互路线
- **统一音频编解码管线（`ModelBestAudioCodec`）**：打通 Android 16 kHz Mono Int16 PCM 麦克风采样与面壁 Float32 PCM / RIFF WAV 双向编解码，以及 `VoxCPM2` / Realtime 下行音频流（24 kHz PCM / WAV 分片）线性重采样至 `AudioTrack` 播放会话，并支持 16 kHz 单声道 `tts_prompt_audio` 自动生成与本地缓存。
- **双协议实时双工适配（`ModelBestRealtimeClient`）**：
  - 支持 `MiniCPM-o 5` FC 双工 v5（`fc_duplex=true`、`protocol_version="5"`、`system.segments` + `system.tools`、1 秒 Unit `input_id` 定步长推送与 `response.tool_call.done -> input.tool_result` 控家闭环）；
  - 兼容 `MiniCPM-o-4.5-Realtime` 普通全双工与 `force_listen` 随时打断；
  - 采用无 15 秒 ping 超时的专用 WebSocket 客户端，防止长系统提示词预填阶段被提前断开，且透传服务端 HTTP/JSON 详情到通话面板。
- **模型自动发现与 STT 解耦**：通过 `ModelBestModelCatalog` 查询 `/v1/models` 并自动校正实时模型 ID（彻底避免模型名不匹配导致的 `HTTP 404`），同时支持设置弹窗手填/点选；新增 `ModelBestRealtimeStt`（纯转写指令 + 关闭语音合成输出）并与豆包 ASR、Android 系统语音识别（Manifest `<queries>` + 离线不可用时自动回退系统 `RecognitionService`）实现彻底解耦三选一。

### 3.5 MCP 标准化与纵深安全路线
- **协议级命名空间隔离**：使用官方 MCP Kotlin SDK + Ktor Streamable HTTP 动态发现工具，统一执行 Schema 净化（`LlmToolSchemaSanitizer`）与入参校验（`McpArgumentValidator`）。
- **纵深防御（Zero-Trust 工具调用）**：
  - **严格白名单**：移除默认放行漏洞，固定 11 个只读工具白名单与 4 个标准写工具白名单，未知工具一律拒绝（`UNKNOWN_DENIED`）。
  - **高风险二次确认**：涉及门锁、安防布撤防、固件升级（`device_firmware_upgrade`）、切换家庭（`switch_home`）等操作强制拦截并弹出人工确认。
  - **防注入与防虚报**：外部/MCP 返回体统一使用 `<untrusted_tool_data>` 隔离并做密钥脱敏（`redactSecrets`）；工具执行后自动触发 `AqaraDeviceController` 有界状态回读，区分已确认、状态不一致与未确认态。

---

## 4. 已实现核心功能

- **端侧大模型与引擎管理**：
  - 一键下载 / 取消 / 删除 / 本地 SAF 导入 `.gguf` 模型，实时展示手机剩余存储与可用内存。
  - 支持在应用内实时切换模型、`纯 CPU 极速` / `Vulkan GPU（实验性）` 硬件开关与下载镜像通道。
  - 展示每次端侧推理的 **首字延迟（TTFT）**、**纯生成速度（tok/s）**、**总耗时**、**运行后端**，并将原生错误原因透出至状态栏。
- **多引擎语音交互与 Mika 式系统悬浮助手**：
  - **语音识别（STT）手动三选一**：`豆包实时语音识别` / `面壁 MiniCPM-o 语音转文字` / `手机系统语音识别（免 Key）`。
  - **语音合成（TTS）双引擎**：`豆包流式 TTS` / `面壁 ModelBest TTS（VoxCPM2，支持温柔/活泼/沉稳等风格前缀）`。
  - **实时通话三模式**：`标准对话管线`、`面壁 MiniCPM-o 5 FC 双工实时通话（支持直调 Aqara MCP 控家）`、`面壁 MiniCPM-o 4.5 实时通话`，并内置 `/v1/models` 一键读取与实时模型 ID 自定义弹窗。
  - 独立透明任务承载 Mika 风格底部悬浮卡片，支持说话停顿 800ms 自动发送、语音播报后持续拾音 3s 自动收尾。
- **智能家居设备直控与 AI 控家**：
  - 主界面空间卡片展示家中设备真实状态，手动开关/调节直接走工具调度，不依赖 LLM。
  - 支持口语化模糊控灯、亮度/色温/开关联合调节（例如「把客厅灯调暖一点」「检查家里哪些灯开着」）。
- **多云端模型与扩展工具生态**：
  - 内置 DeepSeek、OpenAI 兼容接口、Anthropic、Gemini 配置与连通性测试，所有密钥由 Android Keystore 加密存储（`ProviderSecretStore`）。
  - 支持接入 Aqara 官方 MCP 与自定义第三方 MCP Server，并内置时间（`get_current_time`）、手机日历只读（`read_calendar_events`）、位置反地理编码（`get_current_location`）及本地操作日志查询能力。
- **本地自动化、AI 场景与记忆偏好图谱**：
  - 支持一句自然语言由 AI 自动生成家庭场景与自动化规则（`create_ai_scene` / `create_automation`）。
  - 手机端后台自动化支持 **地理围栏（含地图选点）**、**Wi-Fi**、**蓝牙**、**定时闹钟** 与 **传感器轮询** 触发。
  - 基于操作日志挖掘日常习惯（`ProactivePatternMiner` / `ProactiveRecommendationEngine`）主动给出智能建议，并持续沉淀个人偏好知识图谱（`MemoryGraphStore`）。
- **应用内自更新**：
  - 通过公开 HTTPS `update.json` 检查版本、校验 `SHA-256` 并在确认后调起覆盖安装，完整保留用户凭证、偏好配置与已下载的本地 `.gguf` 模型。

---

## 5. 技术优势总结

| 维度 | 核心优势与工程落地 |
| --- | --- |
| **端云融合与零隐式回退** | 端侧、云端、混合三模式清晰可控；纯端侧模式下严禁静默转云端，保障离线可用与数据不出端 |
| **多引擎全双工语音路由** | STT / TTS / 实时通话彻底解耦，豆包 + 面壁 ModelBest（`VoxCPM2` / `MiniCPM-o`）+ 手机系统语音灵活组合并支持 `/v1/models` 自动校验 |
| **移动端硬核性能与自愈** | 骁龙大核绑群 + Arm KleidiAI 微内核 + Flash Attention + KV 前缀复用；同时具备 1-token 加载自检、三层无缝降级、空闲暂停与崩溃哨兵 |
| **真实执行与防虚报闭环** | 零工具调用时拦截虚报、MCP 语义级失败解析、写后有界回读核查，30 用例全链路基准测试（`MiniCpmS2Benchmark30Test`）30/30 通过 |
| **零信任 MCP 安全基线** | 7 大安全加固链路：白名单授权、参数区间/设备归属检查、高风险确认弹窗、Schema 注入清洗与秘密字段脱敏 |
| **全自动化工程校验** | 9 模块解耦 + `:core:voice` MockWebServer 协议单测 + Paparazzi 截图回归 + 20 项 Manifest 权限检查 + CI 隔离签名自动发布 |

---

## 6. 快速体验与本地构建

### 6.1 安装与更新通道（最新：`v1.1.9` / `versionCode = 22`）

- **公开更新源与 Release 下载**：[yangzhanyu1994/aqara-smart-assistant-updates](https://github.com/yangzhanyu1994/aqara-smart-assistant-updates)
- **最新 `v1.1.9` APK 直链（支持覆盖安装，保留凭证与本地模型）**：  
  `https://github.com/yangzhanyu1994/aqara-smart-assistant-updates/releases/download/v1.1.9/aqara-smart-assistant-v1.1.9.apk`
- **默认清单 URL**（`AppUpdateManifest.DEFAULT_MANIFEST_URL`，可在「我的 → 其他设置」覆盖）：  
  `https://raw.githubusercontent.com/yangzhanyu1994/aqara-smart-assistant-updates/main/update.json`

本地清单格式见 [docs/update-manifest.example.json](docs/update-manifest.example.json)，与 `AppUpdateManifest.parse()` 一致（当前 `v1.1.9` 线上示例）：

```json
{
  "version": "1.1.9",
  "versionCode": 22,
  "apkUrl": "https://github.com/yangzhanyu1994/aqara-smart-assistant-updates/releases/download/v1.1.9/aqara-smart-assistant-v1.1.9.apk",
  "sha256": "22b3acc57223e7437911b0b680d40ed3db878c16f4aba1abfd90d4f9585f5c36",
  "notes": "修复面壁实时通话 404 与系统 STT，接入面壁语音转文字、三选一 STT 及 /v1/models 模型探测"
}
```

### 6.2 本地构建与验证环境

- **基础工具链**：JDK 17、Android SDK 35、Build Tools 35.0.0、NDK `27.3.13750724`、Gradle Wrapper `8.11.1`（构建 `:core:local-llm` 时会自动拉取 `llama.cpp b13043` 与 `Vulkan-Headers v1.3.296`）。

```sh
# 1) 校验 20 项必需 Manifest 权限声明
python3 scripts/check-android-manifest-permissions.py

# 2) 运行核心模块与 App 全量单测、Paparazzi 截图校验、Lint 与 Release 打包
./gradlew :core:voice:test :core:local-llm:testDebugUnitTest :core:agent:test :core:skills:test \
  :app:testDebugUnitTest :app:testReleaseUnitTest \
  :app:verifyPaparazziDebug :app:verifyPaparazziRelease :app:lintRelease :app:assembleRelease
```

---

## 7. 文档与发行说明索引

- **架构与开发**：[工程架构](docs/ARCHITECTURE.md) · [构建说明](docs/BUILD.md) · [MCP 接入说明](docs/MCP.md) · [发版流程](docs/RELEASE.md) · [真机验收说明](docs/HANDSET_ACCEPTANCE.md)
- **MiniCPM S2 专项**：[阶段一预研报告](docs/MINICPM_S2_PRE_RESEARCH.md) · [部署与真机运行手册](docs/MINICPM_S2_DEPLOYMENT_AND_RUNBOOK.md) · [架构安全与 30 用例评测报告](docs/MINICPM_S2_EVAL_AND_SUBMISSION.md)
- **历史发行说明**：[v1.1.0](RELEASE_NOTES_v1.1.0.md) · [v1.0.7](RELEASE_NOTES_v1.0.7.md) · [v1.0.6](RELEASE_NOTES_v1.0.6.md) · [v1.0.5](RELEASE_NOTES_v1.0.5.md) · [v1.0.4](RELEASE_NOTES_v1.0.4.md) · [v1.0.3](RELEASE_NOTES_v1.0.3.md) · [v1.0.2](RELEASE_NOTES_v1.0.2.md) · [v1.0.1](RELEASE_NOTES_v1.0.1.md) · [v1.0.0](RELEASE_NOTES_v1.0.0.md)

---

## 8. 最新版本验证记录（`v1.1.9` / `versionCode = 22`）

| 项 | 内容 |
| --- | --- |
| 日期（UTC+8） | 2026-12-08 |
| 提交与版本 | `main`（`3009bd2d` / PR `#31`），`v1.1.9` / `versionCode = 22` |
| 本地与 CI 校验 | 通过 `scripts/check-android-manifest-permissions.py`（20/20）、`:core:voice:test`（含 MockWebServer 协议/目录/STT 单测）、`:core:local-llm:testDebugUnitTest`、`:core:agent:test`、`:core:skills:test`、`:app:testDebugUnitTest`、`:app:testReleaseUnitTest`、`:app:verifyPaparazziDebug`、`:app:verifyPaparazziRelease`、`:app:lintRelease`、`:app:assembleRelease`（1m 37s）；PR `#31` 远程 `Android CI/build` 通过（7m 44s） |
| 签名与产物核验 | `private-release.yml`（Run `47925954152`）签名构建发布成功；APK 内 `.gguf` 数量为 0；签名 APK 实测大小 `91,494,225` B，`SHA-256`：`22b3acc57223e7437911b0b680d40ed3db878c16f4aba1abfd90d4f9585f5c36`，更新源 `curl -sIL` 返回 `HTTP/2 200` |
| 核心变更内容 | 新增 `ModelBestModelCatalog`（`/v1/models` 探测）与 `ModelBestRealtimeStt`；修复实时通话 `HTTP 404` 透传、长 `system` 预填心跳超时与双工 5 秒误挂断；STT 接入豆包 / 面壁 / 手机系统三选一并增加 Manifest `<queries>` 与 `SpeechRecognizer` 回退 |
| 真机状态 | **`v1.1.9` 真机未验证**（`v1.1.8` 用户三星 W25 实机已确认 `VoxCPM2` 测试播报正常出声，并反馈实时 `HTTP 404` 与 STT 问题；`v1.1.9` 已合入发布，待真机升级实测） |

<details>
<summary>历史必读验证记录（v1.0.6 ~ v1.1.8）</summary>

### 必读（v1.1.8 面壁语音首版集成验证记录）

| 项 | 内容 |
| --- | --- |
| 日期（UTC+8） | 2026-12-07 |
| 提交与版本 | `main`（`d6aaa4a7` / PR `#30`），`v1.1.8` / `versionCode = 21` |
| 校验与产物 | PR `#30` `Android CI/build` 通过（6m 54s）；`:core:voice:test`（40 用例）通过；`private-release.yml` Run `47856553885` 签名 APK `91,428,605` B，`SHA-256`：`b8c852c7eadc818d88caef80195a7927ee1c4b7c4b8fd4531bafb2f22bba7fd6` |
| 核心内容与真机反馈 | 接入 `ModelBestStreamingTts`（`VoxCPM2`）、`ModelBestRealtimeClient`（o5 FC 双工 / o4.5）与 `OnDeviceSpeechCollector`；用户实机验证 **`VoxCPM2` 测试播报可发声**，发现 `minicpm-o5-realtime` `HTTP 404` 与按下说话/系统 STT 问题（已在 `v1.1.9` 修复） |

### 必读（v1.1.7 端侧稳定性与性能修复验证记录）

| 项 | 内容 |
| --- | --- |
| 日期（UTC+8） | 2026-12-07 |
| 提交与版本 | `main`（`370dea3` / PR `#28`），`v1.1.7` / `versionCode = 20` |
| 校验与产物 | PR `#28` `Android CI/build` 通过（7m 27s）；`private-release.yml` Run `47835735227` 签名 APK `91,313,917` B，`SHA-256`：`0ed8c32b1c8d643783adf1cd3ffa09febfbf5fa1227949f26536ab67295aad93` |
| 核心修复与真机反馈 | 消除 `destroy_session` 线程池 Double Free 闪退；纯 CPU 彻底隔离 Vulkan（`kCpuOnlyDevices` + 关闭 `offload_kqv`/`op_offload`）；加载期 `probe_context_decode` 1-token 自检 + 三层自动降级；状态栏透出底层失败原因；**用户三星 W25 实机安装 `v1.1.7` 后已可正常使用** |

### 必读（v1.1.0 MiniCPM S2 验证记录）

| 项 | 内容 |
| --- | --- |
| 日期（UTC+8） | 2026-12-07 |
| 分支与版本 | `feature/minicpm-s2`（基于 `origin/main` `7e09b122`），`v1.1.0` / `versionCode = 13` |
| 测试与构建结果 | 本机通过：`scripts/check-android-manifest-permissions.py`（20/20）；`:core:host:test`、`:core:mcp:test`、`:core:llm:test`、`:core:agent:test`、`:core:local-llm:testDebugUnitTest`、`:core:voice:test`、`:core:skills:test`、`:app:testDebugUnitTest`（含 Paparazzi 与 `MiniCpmS2Benchmark30Test` 30/30 通过）、`:app:lintRelease`、`:app:assembleDebug`（`88,847,435` B，v2 签名通过）、`:app:assembleRelease`（`70,614,443` B） |
| 原生库检查 | `arm64-v8a/libminicpm_llama.so`（`5,161,760` B）与 `x86_64/libminicpm_llama.so`（`5,774,024` B）内置，`llvm-nm -D` 验证 5 个 JNI 符号导出；APK 内无 `.gguf` 权重文件 |
| 真机 | **真机未验证**（`adb devices -l` 为空，三星 W25 尚未连接到本机） |

### 必读（仓库公开与发版守卫调整）

| 项 | 内容 |
| --- | --- |
| 日期（UTC+8） | 2026-12-07 |
| 更新人 | Grok Build |
| 测试结果 | 工作流 YAML 校验 / PR CI build（忽略模拟器 smoke 失败）；无应用代码变更；**未真机验证** |
| 来源 | 用户在 Grok Bot 对话中要求将仓库改为公开（2026-12-07 已公开）；同步去掉发版流程中 `visibility == private` 硬性检查，签名密钥仍只存放于 GitHub Environment `private-android-signing`；按用户要求暂不加开源许可 |
| 真机 | **未真机验证**（无应用代码变更） |

### 必读（v1.0.10 Mika 式悬浮卡片验证记录）

| 项 | 内容 |
| --- | --- |
| 日期（UTC+8） | 2026-12-06 |
| 更新人 | Grok Build 云端代理 |
| 测试结果 | 云端：`:app:testDebugUnitTest`（含 Paparazzi 浮层截图、`AssistVoiceLoopTest`）、`:app:assembleDebug`；PR CI build |
| 来源 | 老板反馈 v1.0.9 浮层「全屏太丑」；按 Mika Fork 真机底部白卡（orb/挂断/自动/消息 pill）对齐，透底 AssistActivity，保留 v1.0.9 语音循环与 v1.0.8 TTS/MCP 行为 |
| 真机 | **未真机验证** |

### 必读（v1.0.9 悬浮助手浮层验证记录）

| 项 | 内容 |
| --- | --- |
| 日期（UTC+8） | 2026-12-06 |
| 更新人 | Grok Build 云端代理 |
| 测试结果 | 云端：`:app:testDebugUnitTest`（含 `AssistVoiceLoopTest`）、`:app:assembleDebug`；PR CI build + 单测 |
| 来源 | 老板反馈悬浮窗透底叠主页、布局重叠；独立 Assist 任务 + 不透明浮层 + 800ms 说完自动发送 + 播报后续听 3s 无语音退出 |
| 真机 | **未真机验证** |

### 必读（TTS + 控灯假成功修复验证记录）

| 项 | 内容 |
| --- | --- |
| 日期（UTC+8） | 2026-12-06 |
| 更新人 | Grok Build 云端代理 |
| 测试结果 | 云端：`:core:voice:test`、`:core:mcp:test`、`:app:testDebugUnitTest`（TTS drain 单测；`McpToolPayloadInspectorTest`、`LlmDeviceControlPolicyTest`、`AqaraMcpLlmBridgeTest`）；PR CI 全量 build + 单测 |
| 来源 | 老板 v1.0.7 反馈：① TTS 读几字就停；② 说「关灯」模型称已关但灯未关（MCP 业务错误被当成功 + 未调工具可说成功） |
| 真机 | **未真机验证** |

### 必读（v1.0.7 验证记录）

| 项 | 内容 |
| --- | --- |
| 日期（UTC+8） | 2026-12-06 |
| 更新人 | Grok Build 云端代理 |
| 测试结果 | 云端：`:app:testDebugUnitTest`、`:core:voice:test`、`:app:lintRelease`；**Android 35 emulator launch**（见 PR CI） |
| 模拟器已验证 | 应用冷启动；V3 导航；自定义 MCP 单卡片保存；语音通话界面截图；ASR **101 握手**（MockWebServer 单元测试） |
| 来源 | v1.0.7：修复 v1.0.6 ASR 101 回归、VoiceHost 完成态、第三方 MCP UI/Exa 去重 |
| 真机 | **代码已写完，未真机验证** |

### 必读（v1.0.6 验证记录）

| 项 | 内容 |
| --- | --- |
| 日期（UTC+8） | 2026-12-06 |
| 更新人 | Grok Build 云端代理 |
| 测试结果 | 云端：`:app:testDebugUnitTest`、`:app:lintRelease`（见 PR CI） |
| 来源 | v1.0.6：DeepSeek 内置、Aqara MCP 全量工具、时间/日历只读、第三方 MCP 编辑修复、豆包语音通话可靠性与 UI 改版（含操作日志诊断） |
| 真机 | **代码已写完，未真机验证** |

</details>

---

## 9. 开源许可

暂未添加开源许可（按用户要求先不加）。
