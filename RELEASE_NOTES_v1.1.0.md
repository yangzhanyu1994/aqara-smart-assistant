# Aqara 数字助手 v1.1.0（MiniCPM S2）发布说明

- **版本**：`v1.1.0`（`versionCode = 13`）
- **开发分支**：`feature/minicpm-s2`
- **基准提交**：`origin/main` `7e09b122e3bcae8b61c25f94715dd90b08b41c1b`
- **发布日期**：2026-12-07
- **验证状态**：**代码已写完 / 本机单元测试、Paparazzi、Lint 与 APK 构建全部通过 / 三星 W25 真机未验证**

---

## 核心升级亮点

### 1. 端侧 MiniCPM 本地推理引擎（`:core:local-llm`）
- 集成上游 `ggml-org/llama.cpp`（Tag `b13043`）与 NDK `27.3.13750724` / CMake `3.22.1`，实现 `NativeLlamaEngine` 与 `minicpm_jni.cpp` 端侧推理通道。
- 编译阶段开启 `-ffunction-sections -fdata-sections` 与 `-Wl,--gc-sections -Wl,--exclude-libs,ALL -Wl,--strip-all`：
  - `lib/arm64-v8a/libminicpm_llama.so` 从 `60,811,392` B 缩减至 `5,161,760` B（`4.9M`）；
  - `lib/x86_64/libminicpm_llama.so` 从 `59,962,272` B 缩减至 `5,774,024` B（`5.5M`）；
  - 通过 NDK `llvm-nm -D` 证实 `Java_com_aqaraassistant_localllm_NativeLlamaEngine_native*` 5 个 JNI 动态符号完整导出。
- 严格遵循模型权重外置原则：**APK 内不含任何 `.gguf` 权重文件**，通过 `LocalModelManager` 支持预置模型按需下载（HuggingFace / HF-Mirror）、进度回调、取消重试、GGUF 魔数及 SHA-256 校验、SAF 本地 `.gguf` 导入、低内存自动释放（`AqaraApplication.onTrimMemory`）及空间回收。

### 2. 三种模型运行模式与严格端云隔离
- 在「我的 → 模型配置」与 `ModelRunModePolicy` 中支持三种运行模式：
  - **端侧模式（`ON_DEVICE`）**：仅由本地 MiniCPM 模型执行决策，**严禁在本地模型未就绪或失败时静默回退云端**。
  - **云端模式（`CLOUD`）**：完整保留 v1.0.10 的 DeepSeek、Gemini、Anthropic、OpenAI Compatible 模型接入能力与用户配置。
  - **智能混合模式（`HYBRID`）**：优先使用本地 MiniCPM，仅在用户显式开启「允许回退云端模型」隐私授权且本地不可用时，才调用已配置云端模型并在交互界面标明来源。

### 3. 智能体任务编排与设备状态闭环（`:core:agent`）
- 新增 `SmartHomeAgentOrchestrator` 与确定性 `ToolSelector`：针对轻量端侧模型从全量 MCP 工具集动态裁剪相关子集（默认上限 8 个），内置最大轮次、工具调用次数上限、同参写操作去重、结果未知（`OUTCOME_UNKNOWN`）禁止无条件重试，以及高风险操作人工确认流。
- 强化 `AqaraDeviceController`（`setPowerVerified` / `setBrightnessVerified` / `setColorTemperatureVerified`）：写操作仅发一次，执行有次数上限的只读回读，严格区分 `VERIFIED`、`SUBMITTED_UNCONFIRMED`、`STATE_MISMATCH` 与 `FAILED`，阻止模型虚报成功。

### 4. MCP 安全专项加固（7 个核心文件）
- 修复 `AqaraMcpChatRuntime.kt` 中 `AqaraMcpLlmAuthorization.permits()` 默认放行漏洞，改为默认拒绝未知工具，仅放行明确白名单只读/标准写工具。
- 在 `McpRuntime.kt`、`LlmToolSchemaSanitizer.kt`、`LlmDeviceControlPolicy.kt` 中落地参数 Schema 校验、数值范围约束（亮度 `1..100`、色温 `2700..6500`、温度 `16..32`）、设备 ID 归属校验、门锁/安防/固件升级/切换家庭高风险分级。
- 在 `CustomMcpRuntime.kt`、`McpToolPayloadInspector.kt` 中加入超深嵌套防护（`MAX_DEPTH = 32`）、不可信外部 MCP 输出包装（`<untrusted_tool_data>`）及敏感密钥/Token 自动脱敏。

### 5. Skills 协同、多模态能力边界与悬浮窗体验
- 新增 `SkillAgentBridge`（`:core:skills`）：在不破坏固定步骤与 SHA-256 指纹安全设计的前提下，按意图筛选启用中的技能并格式化执行审计记录。
- 新增多模态能力边界校验（`LocalMiniCpmGateway` 拦截纯文本模型接收图像请求）与 `VisualDeviceMatcher`（严格结合真实 Aqara MCP 设备目录定位设备，目录歧义时拒绝猜测控灯）。
- 保留 v1.0.10 Mika 风格底部白色悬浮卡片与蓝色点阵球，扩展本地/云端模型徽标、工具执行状态与用户中止任务按钮（Paparazzi 截图基准全数通过）。

---

## 本机构建与验证记录

| 检查项 | 执行结果 | 备注 |
| --- | --- | --- |
| `python3 scripts/check-android-manifest-permissions.py` | **PASS** | `OK: all 20 required permissions present` |
| 全量测试与 Lint（`:core:host:test` `:core:mcp:test` `:core:llm:test` `:core:agent:test` `:core:local-llm:testDebugUnitTest` `:core:voice:test` `:core:skills:test` `:app:testDebugUnitTest` `:app:lintRelease`） | **PASS** | 含 Paparazzi 截图测试与 `MiniCpmS2Benchmark30Test`（30/30 通过） |
| `:app:assembleDebug` | **PASS** | `88,847,435` B；SHA-256：`ad4564f4cdd5c0e73c731db723e3434169947559bfa271e6d0bb9867cd216d3f`；`apksigner verify` v2 通过 |
| `:app:assembleRelease` | **PASS** | `70,614,443` B；SHA-256：`3960b0e8cf8c919369a261dc7c5d9785d8b70e0e25b681beb91fd54639f9fc4b` |
| 三星 W25 真机实测 | **真机未验证** | 本机无物理设备连接，待接入实机导入 `.gguf` 权重后完成端侧闭环实测 |
