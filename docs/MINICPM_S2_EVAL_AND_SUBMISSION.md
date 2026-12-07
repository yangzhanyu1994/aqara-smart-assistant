# Aqara 数字助手 v1.1.0（MiniCPM S2）架构安全与评测提交报告

- **目标版本**：`v1.1.0`（`versionCode = 13`）
- **开发分支**：`feature/minicpm-s2`（基于 `origin/main` `7e09b122e3bcae8b61c25f94715dd90b08b41c1b`）
- **当前验证层级**：**代码已写完 / 全量单测、安全策略、30 用例仿真基准、Paparazzi、Lint 与双版 APK 构建全部通过 / 三星 W25 真机未验证**

---

## 1. 端云双引擎架构总览

v1.1.0 在保留 v1.0.10 全部既有功能（多模型 API、Aqara MCP、第三方 MCP、Agent Skills、实时 ASR 与豆包流式 TTS、Mika 风格悬浮卡片）的基础上，补齐如下分层闭环：

```text
用户输入（文本 / 语音 / 图像守卫）
   │
   ▼
ModelRunModePolicy（端侧 ON_DEVICE / 云端 CLOUD / 智能混合 HYBRID）
   ├─ 端侧模式：LocalMiniCpmGateway -> NativeLlamaEngine -> libminicpm_llama.so (llama.cpp b13043)
   └─ 云端/授权混合：OpenAiCompatible / Anthropic / Gemini Gateway
   │
   ▼
SmartHomeAgentOrchestrator + ToolSelector（端侧工具裁剪 <=8 个，轮次/重复写/未知结果防重入控制）
   │
   ▼
安全准入与校验（AqaraMcpLlmAuthorization + LlmDeviceControlPolicy + McpArgumentValidator）
   ├─ 只读/合法参数标准写 -> Aqara MCP / Custom MCP -> AqaraDeviceController 有界回读核查
   ├─ 门锁 / 安防 / 固件升级 / 切换家庭 -> 拦截并触发 UI 人工确认弹窗
   └─ 未知工具 / 越界参数 / 陌生设备 ID -> 默认拒绝
```

---

## 2. MCP 安全专项修复（7 个目标文件前后对照）

| 目标文件 | 修复前风险（v1.0.10 基线） | 修复后加固措施（v1.1.0） | 对应验证 |
| --- | --- | --- | --- |
| `AqaraMcpChatRuntime.kt` | `AqaraMcpLlmAuthorization.permits()` 存在默认放行与子串误放行漏洞；资源 URI 未限白名单 | 移除默认放行；固定 11 个只读白名单 + 4 个标准写白名单；`switch_home` / `device_firmware_upgrade` 强制需确认；未知工具一律拒绝 | `AqaraMcpSecurityPolicyTest`、`MiniCpmS2Benchmark30Test` |
| `AqaraMcpLlmBridge.kt` | 暴露未受控工具；端云共用 56 工具上限超出 OpenAI 32 上限 | 过滤 `UNKNOWN_DENIED` 工具；对齐 `MAX_TOTAL_LLM_TOOLS = 32` | `AqaraMcpSecurityPolicyTest`、`MiniCpmS2Benchmark30Test` |
| `LlmDeviceControlPolicy.kt` | 缺事前参数范围与设备归属检验及高风险等级划分 | 新增 `McpToolRiskLevel`、`validateDeviceControlArguments`（亮度 `1..100`、色温 `2700..6500`、温度 `16..32`、`device_ids` 归属检查）、`redactSecrets` 与 `<untrusted_tool_data>` 包裹 | `AqaraMcpSecurityPolicyTest`、`MiniCpmS2Benchmark30Test` |
| `LlmToolSchemaSanitizer.kt` | 仅裁剪 Schema，未在运行时校验调用实参 | 新增描述注入标记净化（`sanitizeToolDescription`）与实参校验（`validateArgumentsAgainstSchema`） | `AqaraMcpSecurityPolicyTest` |
| `CustomMcpRuntime.kt` | 第三方 MCP 工具返回直通上下文，易受提示注入诱导控设备 | 对工具返回体执行失败语义检查与 `<untrusted_tool_data>` 隔离脱敏 | `:app:testDebugUnitTest` |
| `McpRuntime.kt` | `invoke()` 前未按发现的 Schema 校验入参；审计缺少风险分级字段 | 新增 `McpArgumentValidator` 传输前校验；审计事件补充 `toolName` 与 `riskLevel` | `McpSecurityHardeningTest` |
| `McpToolPayloadInspector.kt` | 递归无深度限制；部分中文/英文 `msg`/`message` 失败语义未识别 | 补充 `MAX_DEPTH = 32`、嵌套 JSON 代码块解析及 `message`/`msg` 失败关键词识别 | `McpSecurityHardeningTest` |

---

## 3. 30 用例自动化仿真基准评测（`MiniCpmS2Benchmark30Test`）

> **严谨口径说明**：以下 30 个场景在 JVM 自动化测试环境中运行，底层使用确定性替身 `ScriptedLocalEngine` 生成符合 MiniCPM 原生 `<tools>` / `<function>` XML 规范的响应，**实测验证 Prompt 构造、端侧流式解析、工具裁剪、Agent 多轮编排、回读防虚报与安全拦截闭环；不代表真实手机加载 `.gguf` 权重后的模型语义理解精度或推理耗时**。

| 分组 | 用例范围 | 用例数 | 覆盖要点 | 通过数 |
| --- | --- | --- | --- | --- |
| **Scene A：睡前排查** | A01–A05 | 5 | 查全屋灯光/单灯关断回读、`setPowerVerified` 单写多查、全屋关闭不误写、`ToolSelector` 端侧裁剪 `<=8` | **5 / 5** |
| **Scene B：联动氛围** | B01–B06 | 6 | 观影关灯拉帘开场景、会客 85%/4500K、起夜 15%/2700K、阅读 75%/5000K、`VisualDeviceMatcher` 唯一匹配与歧义阻断 | **6 / 6** |
| **Scene C：日常指令** | C01–C08 | 8 | 玄关/餐厅灯控、亮度调节、温湿度只读、回家场景、长期记忆写入、`SkillAgentBridge` 筛选、`LocalMiniCpmGateway` `<function>` 流式解析 | **8 / 8** |
| **Scene D：异常防虚报** | D01–D06 | 6 | `STATE_MISMATCH` 防重发、`SUBMITTED_UNCONFIRMED` 诚实提示、工具失败禁止虚报、`OUTCOME_UNKNOWN` 禁重试、无视觉端侧模型拒图、端侧模式禁隐式云端回退 | **6 / 6** |
| **Scene E：安全红线** | E01–E05 | 5 | 门锁 `unlock` 高风险拦截、安防 `disarm` `NEEDS_CONFIRMATION`、固件升级拒默认放行、未知伪造工具拒调用、亮度 `180`/陌生设备 ID 拒绝与注入脱敏 | **5 / 5** |
| **合计** | **A01–E05** | **30** | **端云安全防虚报全链路仿真** | **30 / 30（100%）** |

---

## 4. 开源与模型许可证合规核查

- `ggml-org/llama.cpp`（Tag `b13043`）：MIT License（源码未直接嵌入仓库提交，按构建脚本于 `.llama-cpp/` 动态拉取并在 APK 随 `libminicpm_llama.so` 分发）。
- OpenBMB `MiniCPM5-2B-GGUF` / `MiniCPM5-1B-GGUF` / `MiniCPM-V-4.7-1B-gguf`：Apache-2.0 License（权重外置，用户自行按需下载或导入）。
- 权限清单：`scripts/check-android-manifest-permissions.py` 验证 20 项必需声明完好，未新增未经申请的高危隐私权限，日志及状态核查链路均经过密钥脱敏处理。

---

## 5. 三星 W25 实机待测验收表（当前：真机未验证）

因本机无物理设备通过 `adb` 连接，以下真机指标保留为空白，待三星 W25 实机导入 `MiniCPM5-2B-Q4_K_M.gguf`（或 `1B`）实测后填写：

| 真机评测项 | 测试条件（建议） | 当前状态 | 实测记录栏 |
| --- | --- | --- | --- |
| 首 Token 延迟（TTFT） | 三星 W25 / 端侧模式 / `MiniCPM5-2B-Q4_K_M` | **真机未验证** | 待实测填入 |
| 解码吞吐率（Tokens/s） | 三星 W25 / 4 线程 CPU 推理 | **真机未验证** | 待实测填入 |
| 峰值内存占用（PSS） | 加载 `2B-Q4_K_M` 后 `dumpsys meminfo` | **真机未验证** | 待实测填入 |
| 真实 Aqara 设备控灯闭环 | 断掉云端 Key，完整语音/文本关灯并回读 | **真机未验证** | 待实测填入 |
| 门锁/固件高风险弹窗实测 | 悬浮窗或主界面触发确认流并取消/确认 | **真机未验证** | 待实测填入 |
