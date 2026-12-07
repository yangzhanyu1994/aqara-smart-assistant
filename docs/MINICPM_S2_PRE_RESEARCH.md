# Aqara 数字助手 v1.1.0（MiniCPM S2）阶段一预研报告

- **编制日期**：2026-12-07
- **开发分支**：`feature/minicpm-s2`
- **基准远端提交**：`origin/main` `7e09b122e3bcae8b61c25f94715dd90b08b41c1b`（已包含 `v1.0.10` `a459465e` 及之后的公开仓库 CI 守卫调整 `#20`）
- **预研范围**：代码同步与基线测试、7 个 MCP 安全文件逐项审计、核心模型/浮窗接口盘点、Android NDK/CMake 工具链就绪、MiniCPM GGUF 与 `llama.cpp` 端侧推理兼容性查证。

---

## 1. 基线同步与自动化测试结果

- **Git 分支**：已基于最新 `origin/main`（`7e09b122`）创建并切换到 `feature/minicpm-s2`，工作区在写入本报告前干净。
- **全量单元与快照测试**（`./gradlew test --console=plain`）：
  - 结果：**BUILD SUCCESSFUL**（耗时 2m 28s，135 actionable tasks: 131 executed, 4 up-to-date）。
  - 覆盖 `:core:host:test`、`:core:mcp:test`、`:core:skills:test`、`:core:llm:test`、`:core:voice:test`、`:designsystem:testDebugUnitTest` 及 `:app:testDebugUnitTest` / `:app:testPreviewUnitTest` / `:app:testReleaseUnitTest`（含 Paparazzi 浮层截图测试）。
- **权限红线脚本**（`python3 scripts/check-android-manifest-permissions.py`）：
  - 结果：**PASS**（`OK: all 20 required permissions present`）。后续不得移除既有 20 项声明，且新增权限须审慎并尽量复用已有能力（如视觉拍照/相册可选优先通过 `ActivityResultContracts.TakePicturePreview` / `PickVisualMedia` 避免不必要高危存储权限扩张）。

---

## 2. 本机 Android 原生编译环境现状

通过 `$ANDROID_HOME/cmdline-tools/latest/bin/android sdk install` 已在 `/Users/myworkspace/Library/Android/sdk` 安装就绪：
- **JDK**：OpenJDK 17.0.21.1（`JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home`）
- **Android SDK**：`compileSdk = 35`，`minSdk = 33`，`targetSdk = 35`
- **Android NDK**：`ndk/27.3.13750724`（已安装完成）
- **CMake**：`cmake/3.22.1`（已安装完成；本机 Homebrew 亦安装有全局 `cmake`）
- **真机连接现状**：当前 `adb devices -l` 输出为空，三星 W25 尚未连接到本机。

---

## 3. 架构与关键接口盘点

### 3.1 模块结构（`settings.gradle.kts`）
当前包含 7 个模块：`:app`、`:core:host`、`:core:mcp`、`:core:skills`、`:core:llm`、`:core:voice`、`:designsystem`。
- `app/build.gradle.kts` 当前：`versionCode = 12`、`versionName = "1.0.10"`、AGP `8.10.1`、Kotlin `2.2.21`、Compose BOM `2024.12.01`、Ktor `3.2.3`、MCP Kotlin SDK `0.10.0`。

### 3.2 统一模型接口与路由（`core/llm` & `app/.../model`）
- **`LlmGateway`**（`core/llm/.../LlmGateway.kt`）：
  - `fun stream(request: LlmRequest): Flow<LlmEvent>`
  - `LlmRequest(model: String, messages: List<LlmMessage>, tools: List<LlmToolDefinition> = emptyList())`
  - `LlmMessage`：`System(text)` / `User(text)` / `Assistant(text, proposals)` / `ToolResult(callId, text)`
  - `LlmEvent`：`TextDelta(text)` / `ToolProposed(proposal)` / `Finished(reason)`
  - `LlmFailure`：`INVALID_REQUEST`、`CREDENTIAL_UNAVAILABLE`、`HTTP_ERROR`、`INVALID_STREAM`、`TRANSPORT`（新增本地推理错误或复用扩展需评估，如 `MODEL_NOT_READY` / `LOCAL_INFERENCE_FAILED` / `CONTEXT_EXCEEDED`）
  - **缺口**：`LlmMessage.User(val text: String)` 目前仅支持纯文本，尚无图像/多模态附件字段，且 `LlmGateway` 暂无能力声明接口（是否支持工具调用、是否支持视觉输入、上下文上限、是否为本地模型等）。
- **`TextModelProfile` & `TextModelProtocol`**（`app/.../model/TextModelProfile.kt`）：
  - `enum class TextModelProtocol { OPENAI_COMPATIBLE, ANTHROPIC, GEMINI_NATIVE }`
  - `create()` 强制校验 `endpoint` 必须是 `https://...`（`GEMINI_NATIVE` 除外）。
  - `LlmClientFactory.kt`：`openTextModelGateway(profile, apiKey)` 按 `protocol` 返回对应 `LlmGateway`；`textModelSupportsTools(profile)` 目前仅排除了 `GEMINI_NATIVE`。
  - **适配要点**：若引入 `LOCAL_MINICPM` 协议或独立的运行模式（端侧 / 云端 / 智能混合），需保留现有 `TextModelProfile` JSON 持久化兼容（`decodeProfilesJson` 不崩溃且能平滑迁移），同时不能硬套 HTTPS `endpoint` 或 API Key 校验。

### 3.3 悬浮助手现状（`AssistActivity` / `AssistFloatingOverlay` / `AssistVoiceLoop`）
- `AqaraApplication` 实现了 `ViewModelStoreOwner`，`AssistActivity` 通过 `appHomeModel()` 与 `MainActivity` 共享同一个 `V3LocalHomeModel` 单例。
- `AssistFloatingOverlay.kt` 已按 v1.0.10 Mika 风格实现底部白卡：蓝色点阵球 `AssistDottedSphere`、标题/状态文本、「挂断」与关闭按钮、底部 `AssistMessagePill()`（含拍照/相册图标位，目前仅静态展示尚未绑定交互）。
- `AssistVoiceLoop.kt` 定义 `AssistVoicePhase { Idle, Listening, Processing, Speaking }`，并实现 800ms 尾音静音截断与播报后 3s 空闲退出策略。
- **需扩展点**：任务书第 12 节要求在保留现有点阵球和白卡交互的前提下，新增本地模型加载状态、本地推理状态、当前模型标识、工具执行状态、任务中止能力及（条件允许时的）图像输入入口。

### 3.4 `MainActivity.kt` 工具编排现状
- `V3LocalHomeModel.executeLlmWithHomeTools`（`MainActivity.kt#L1594-L1750`）目前直接拼接全部 `smartHomeToolDefinitions()` + `aqaraMcpChatRuntime.loadLlmToolDefinitions(...)` + `customMcpTools`，通过 `LlmToolAggregate.truncateForModel` 上限裁剪到 56 个工具，最多执行 `repeat(3)` 轮工具调用循环。
- **端侧模型痛点**：若把几十个工具的完整 JSON Schema 直接喂给 1B/2B 本地 MiniCPM 模型，不仅会超出或挤占端侧上下文窗口、大幅拖慢 Prefill 速度，还会降低小参数模型选工具的准确率。这印证了任务书建议提取 `core/agent` 编排层、按任务意图做确定性前置工具筛选（Tool Filtering）与受控循环的必要性。

---

## 4. MCP 安全专项审计报告（任务书第 8 节 7 个指定文件）

逐一审计指定文件后，发现以下具体安全隐患与待修点：

1. **`AqaraMcpChatRuntime.kt`（高危）**：
   - **`AqaraMcpLlmAuthorization.permits()` 默认放行漏洞**（`L205-L212`）：
     - `if (name.endsWith("_inquiry") || name.contains("history") || name.contains("log")) return true`：仅靠子串 `contains("history")` 或 `contains("log")` 放行，若远端新增或伪装包含该子串的写/删工具（如 `clear_history`、`delete_log`）会被无条件放行。
     - `if (name in writeTools) return true`：包含 `switch_home` 和 `device_firmware_upgrade`，没有任何二次确认或阻断保护！
     - **最严重的是第 211 行**：`return name !in setOf("device_firmware_upgrade") || arguments.isNotEmpty()` —— 意味着**任何未识别的新工具都会默认放行（`return true`）**，甚至连 `device_firmware_upgrade` 只要带了任意参数也会被直接放行！完全违背白名单/默认拒绝原则。
   - **`ensureRuntime`（`L106-L150`）与 `McpTool` 描述注入**：工具描述直接透传至 LLM（在 `AqaraMcpLlmBridge.kt` 截取 400 字），未做提示注入特征清洗；`readResourceForLlm` 直接将远程 resource 原文截断 9000 字返回模型上下文，且未限制 `uri` scheme 或白名单。

2. **`AqaraMcpLlmBridge.kt`（中/高危）**：
   - **`toLlmDefinitions` 全量暴露高危写工具**：将服务端发现的所有工具（包含 `device_firmware_upgrade`、`switch_home`、`automation_enable_disable`）直接暴露给 LLM，且没有风险分级元数据。
   - **`LlmToolAggregate.MAX_TOTAL_LLM_TOOLS = 56`**：而 `OpenAiCompatibleGateway.kt#L112` 硬编码 `MAX_TOOLS = 32`！当 Aqara 工具 + 本地工具 + 第三方 MCP 工具超过 32 个时，使用 OpenAI 兼容协议模型会直接触发 `INVALID_REQUEST` 报错。

3. **`LlmDeviceControlPolicy.kt`（中/高危）**：
   - 仅有被动事后关键词检测（`toolResultLooksLikeFailure`）和提示词纪律约束，缺乏**主动的事前参数/范围校验**与**风险等级判定**：
     - 未拦截高风险控制（如门锁解锁、安防布撤防、固件升级、切换家庭）；
     - 未在代码层校验 `control_light` / `device_status_control` 的 `brightness`（1..100）、`color_temperature`（2700..6500）、设备归属（是否属于当前家庭合法设备列表，防止模型幻觉或注入伪造 `endpointId`）。
   - `AQARA_WRITE_REMOTE_NAMES` 仅含 3 个工具，遗漏了 `automation_enable_disable`、`switch_home`、`device_firmware_upgrade`。

4. **`LlmToolSchemaSanitizer.kt`（中危）**：
   - 仅做字段白名单和深度/长度裁剪，未做**调用时参数值（Runtime Arguments）与 Schema 的校验**（类型检查、必填字段、数值上下界、枚举、字符串长度与非法字符限制）。

5. **`CustomMcpRuntime.kt`（高危）**：
   - **提示注入风险**：`formatToolResult`（`L118-L146`）直接提取第三方 MCP 返回文本并送入 LLM，没有外层不可信数据包裹隔离（例如明确标记 `[UNTRUSTED_EXTERNAL_MCP_DATA]` 及反注入指令），也没有检测敏感模式或阻止将结果当作系统指令。
   - **工具描述/参数风险**：`CustomMcpLlmBridge.toLlmDefinitions`（`CustomMcpModels.kt#L176-L195`）固定忽略了工具自身危险说明且未在调用前阻断跨服务越权；若第三方 MCP 工具返回内容诱导 LLM 调用 `control_light` / `aqara__device_status_control`，当前循环无任何溯源/隔离阻断。
   - **安全亮点**：`CustomMcpRuntime.buildRuntime` 仅放行 `profile.tools[id.name] == true`（白名单开关，且默认关闭），`CustomMcpServerProfile` 强制 `https://` URL，需保持并继续加强。

6. **`McpRuntime.kt`（低/中危）**：
   - 核心架构稳健：默认拒绝授权（`McpAuthorization { _, _ -> false }`）、禁止结果未知的写操作自动重试、限制页数（20）与工具数（1000）、审计钩子、HTTPS 强制校验与脱敏 `toString()`。
   - **改进点**：在 `invoke()` 阶段未校验参数是否匹配发现到的 `ToolDescriptor.inputSchemaJson`；`McpAuditEvent` 只记录 `serverId/operation/outcome`，可补充 `toolName` 与风险分类以支持可审计智能体要求；`timeoutMillis` 默认 15s 对端侧/多步工具编排可保持按需可配。

7. **`McpToolPayloadInspector.kt`（低/中危）**：
   - 检查了常见的 `isError` / `success` / `error` / `status` / `code` 字段，但：
     - `successfulCodes` 与 `failedStatuses` 覆盖有限，未检查部分 Aqara 返回里的 `msg` / `message` 错误关键词（如 `AqaraDeviceController.UniversalReply.acknowledged` 中正则 `fail|error|失败|错误`），且 `walk` 递归未设最大深度限制，遇到超深嵌套 JSON 存在栈溢出风险。

---

## 5. MiniCPM 本地推理与模型技术预研（P0 核心结论）

### 5.1 候选模型实际核查（HuggingFace OpenBMB 官方仓库）
全部以下候选模型均已通过 HuggingFace API 实测核查存在，且**许可证均为 `apache-2.0`**（符合赛事与任务书第 3.8 条要求）：

| 模型系列 | HuggingFace 仓库 | 架构 / `model_type` | 代表量化文件与精确字节数 | 端侧适用性评估 |
| :--- | :--- | :--- | :--- | :--- |
| **MiniCPM5-2B**（推荐主文本 Agent 模型） | `openbmb/MiniCPM5-2B-GGUF` | `LlamaForCausalLM` (`llama`, 42 层, hidden=2048, ctx=131072) | `MiniCPM5-2B-Q4_K_M.gguf` (**1,561,318,368 B ≈ 1.45 GB**)<br>`MiniCPM5-2B-Q8_0.gguf` (2.50 GB) | **P0 首选**。标准 Llama 架构，`llama.cpp` 原生支持，专为端侧 Agent tool-use 优化，内存占用约 ~2.0–2.5 GB（三星 W25 12GB/16GB RAM 完全胜任）。 |
| **MiniCPM5-1B**（轻量备选） | `openbmb/MiniCPM5-1B-GGUF` | `LlamaForCausalLM` (`llama`, 24 层, hidden=1536, ctx=131072) | `MiniCPM5-1B-Q4_K_M.gguf` (**688,065,920 B ≈ 656 MB**)<br>`MiniCPM5-1B-Q8_0.gguf` (1.07 GB) | **P0 极速轻量档**。下载体积小、加载极快、发热低，可与 2B 并列放在模型管理列表供低内存/快速体验切换。 |
| **MiniCPM-V-4.6 / 4.7-1B**（P1 轻量化视觉候选） | `openbmb/MiniCPM-V-4.6-gguf`<br>`openbmb/MiniCPM-V-4.7-1B-gguf` | 多模态视觉-语言模型 | `MiniCPM-V-4_6-Q4_K_M.gguf` (504.6 MB) + `mmproj-model-f16.gguf` (1057.4 MB)<br>`MiniCPM-V-4_7-1B-Q4_K_M.gguf` (640.9 MB) + `mmproj-model-f16-4x.gguf` (859.3 MB) | 需配套下载 `mmproj` 视觉编码器（合计 ~1.5 GB），`llama.cpp` 的 `tools/mtmd/models/minicpmv.cpp` 提供原生支撑。 |
| **MiniCPM-V-4**（4.1B 视觉模型） | `openbmb/MiniCPM-V-4-gguf` | `MiniCPMV` (MiniCPM4-3B + SigLIP2) | `ggml-model-Q4_K_M.gguf` (2.04 GB) + `mmproj-model-f16.gguf` (914.4 MB) | 总计约 2.95 GB，适合高配机后续验证。 |
| **MiniCPM4-8B** | `openbmb/MiniCPM4-8B-GGUF` | `MiniCPMForCausalLM` | `MiniCPM4-8B-Q4_K_M.gguf` (4.62 GB) | 体积偏大，不作为默认主推，可放扩展列表。 |

> **关键发现（Tool Calling 协议）**：  
> 实测抓取 `openbmb/MiniCPM5-2B/raw/main/chat_template.jinja` 与 `openbmb/MiniCPM5-1B/raw/main/chat_template.jinja` 确认：
> 1. MiniCPM5 使用 `<|im_start|>system` / `user` / `assistant` 对话格式，支持 `<think>...</think>` 开关（`enable_thinking = false` 可关闭冗长思维链以显著降低端侧延迟！）。
> 2. 工具定义通过 `<tools>\n{json}\n</tools>` 注入 system prompt。
> 3. 工具调用输出为 XML 形式：`<function name="..."><param name="...">...</param></function>`（含 CDATA 多行支持），工具返回以 `<|im_start|>user\n<tool_response>\n...\n</tool_response><|im_end|>` 喂回模型。
> 4. 上游 `ggml-org/llama.cpp`（当前最新 tag `b13043`）的 `common/chat.cpp`（`L1596-1601`）已原生内置 `common_chat_params_init_minicpm5` 模板与工具调用解析器，同时我们在 Kotlin 侧也需配备健壮的 `<function ...>` XML 解析 + JSON 回退解析器与单元测试，防止 GGUF 内嵌模板差异导致无法识别工具调用。

### 5.2 推理引擎方案选型建议
- **首选方案：`ggml-org/llama.cpp`（C++17 原生编译为 Android `arm64-v8a` JNI `.so` 库，独立 `:core:local-llm` 模块）**
  - 参考上游 `examples/llama.android/lib`：使用 `BUILD_SHARED_LIBS=ON`、`GGML_NATIVE=OFF`、`GGML_CPU_ALL_VARIANTS=ON`、`GGML_BACKEND_DL=ON`、`GGML_CPU_KLEIDIAI=ON`（针对 ARM64 开启 KleidiAI / dotprod / i8mm 动态特征分派，兼容三星 W25 旗舰骁龙芯片并大幅提升 Prefill 与 Decode 速度）。
  - 优先先稳定打通 **CPU（KleidiAI + OpenMP + NEON/i8mm/dotprod）** 路径，不强制在第一天捆绑高风险 Vulkan 驱动兼容性问题；`mtmd`（`tools/mtmd`）可在 CMake 中条件/同库接入以支撑 P1 的 `MiniCPM-V` 图像编码。
  - **代码引入方式**：通过 Gradle 外部依赖拉取固定 tag 的 `llama.cpp` 源码（或作为可控版本源码树/archive cache，确保离线构建与 CI 可复现；需注意 CMake 最低版本：上游 `examples/llama.android` 写了 `3.31.6`，但我们的 `core/local-llm` 自己的 `CMakeLists.txt` 可与 `llama.cpp` 根 `CMakeLists.txt` 要求对齐——检查根 `CMakeLists.txt` 要求后决定是否用已安装的 `3.22.1` 或补装 `3.31.6`）。
  - **国内/真机下载可及性**：HuggingFace 在国内直连可能较慢或受限，模型管理器应支持官方 HuggingFace URL、镜像/自定义下载源（或预设兼容镜像）以及**本地 `.gguf` 文件导入（SAF `OpenDocument`）**，确保三星 W25 演示 100% 不受网络波动阻塞。

---

## 6. 建议提交给规划阶段的下一步决策要点
1. **锁定首选验证模型与推理引擎**：以 `llama.cpp`（ARM64 JNI，Kotlin `:core:local-llm` 模块）+ `MiniCPM5-2B-Q4_K_M.gguf`（主推）/ `MiniCPM5-1B-Q4_K_M.gguf`（轻量）作为 P0 默认文本 Agent 组合；`MiniCPM-V-4.6` / `4.7-1B` 作为 P1 视觉接入目标。
2. **确认 `core/local-llm` 源码组织方式**：建议采用固定 release tag（如 `b13043` 或近期稳定 tag）源码引入或 git submodule / gradle download task，并在 macOS 上先跑通 `arm64-v8a` + `x86_64`（可选）原生编译和纯 JVM 解析/Mock 单元测试。
3. **启动 P0 分阶段编码顺序**：
   - 阶段二：MCP 安全专项修复（7 个文件）+ `core/agent` 统一执行闭环与设备状态强核查 + 单元测试；
   - 阶段三：`:core:local-llm`（C++/JNI + 模型下载/校验/导入/生命周期管理 + `LocalMiniCpmGateway` 实现 `LlmGateway`）+ 三模式设置 UI（端侧 / 云端 / 智能混合）+ 悬浮助手状态扩展；
   - 阶段四：P1 视觉多模态 & Skills 联动 & 30 条自动化评测集与交付文档整理。
