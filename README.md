# Aqara 智慧助手

基于多模型 API、MCP、实时语音识别与豆包流式语音合成的 AI 智能家居控制应用。

## 项目范围

- 端云双引擎架构：支持 **MiniCPM 端侧本地推理**（`llama.cpp` + 按需加载 `.gguf`）与多云端模型 API，支持端侧、云端、智能混合三种运行模式。
- 通过统一智能体编排与安全策略（默认拒绝未知工具、高风险操作二次确认、状态回读防虚报）安全驱动智能家居设备。
- 通过 Aqara MCP 与第三方 MCP 接入智能家居及外部工具能力，复用安全声明式 Agent Skills。
- 支持实时语音识别、豆包流式语音合成播报与 Mika 风格系统级悬浮助手。

## 视觉基准

采用已确认的 [Figma V3 设计稿](https://www.figma.com/design/ZJfo7MB0IOY42a994XyWhP?node-id=12-102)：烟灰玻璃、沉浸式空间、立体设备材质与 Gemini 式动态流光。

## 当前状态

Android 优先的智能家居 AI Host v1.1.0（MiniCPM S2）。Kotlin + Jetpack Compose，minSdk 33，targetSdk 35，versionCode 13。

- [v1.1.0 发行说明](RELEASE_NOTES_v1.1.0.md)
- [MiniCPM S2 阶段一预研报告](docs/MINICPM_S2_PRE_RESEARCH.md)
- [MiniCPM S2 部署与真机运行手册](docs/MINICPM_S2_DEPLOYMENT_AND_RUNBOOK.md)
- [MiniCPM S2 架构安全与评测报告](docs/MINICPM_S2_EVAL_AND_SUBMISSION.md)
- [架构](docs/ARCHITECTURE.md)
- [构建](docs/BUILD.md)
- [v1.0.6 发行说明](RELEASE_NOTES_v1.0.6.md)
- [v1.0.5 发行说明](RELEASE_NOTES_v1.0.5.md)
- [v1.0.4 发行说明](RELEASE_NOTES_v1.0.4.md)
- [v1.0.3 发行说明](RELEASE_NOTES_v1.0.3.md)
- [v1.0.2 发行说明](RELEASE_NOTES_v1.0.2.md)

## 必读（v1.1.0 MiniCPM S2 验证记录）

| 项 | 内容 |
| --- | --- |
| 日期（UTC+8） | 2026-12-07 |
| 分支与版本 | `feature/minicpm-s2`（基于 `origin/main` `7e09b122`），`v1.1.0` / `versionCode = 13` |
| 测试与构建结果 | 本机通过：`scripts/check-android-manifest-permissions.py`（20/20）；`:core:host:test`、`:core:mcp:test`、`:core:llm:test`、`:core:agent:test`、`:core:local-llm:testDebugUnitTest`、`:core:voice:test`、`:core:skills:test`、`:app:testDebugUnitTest`（含 Paparazzi 与 `MiniCpmS2Benchmark30Test` 30/30 通过）、`:app:lintRelease`、`:app:assembleDebug`（`88,847,435` B，v2 签名通过）、`:app:assembleRelease`（`70,614,443` B） |
| 原生库检查 | `arm64-v8a/libminicpm_llama.so`（`5,161,760` B）与 `x86_64/libminicpm_llama.so`（`5,774,024` B）内置，`llvm-nm -D` 验证 5 个 JNI 符号导出；APK 内无 `.gguf` 权重文件 |
| 真机 | **真机未验证**（`adb devices -l` 为空，三星 W25 尚未连接到本机） |

## 必读（仓库公开与发版守卫调整）

| 项 | 内容 |
| --- | --- |
| 日期（UTC+8） | 2026-12-07 |
| 更新人 | Grok Build |
| 测试结果 | 工作流 YAML 校验 / PR CI build（忽略模拟器 smoke 失败）；无应用代码变更；**未真机验证** |
| 来源 | 用户在 Grok Bot 对话中要求将仓库改为公开（2026-12-07 已公开）；同步去掉发版流程中 `visibility == private` 硬性检查，签名密钥仍只存放于 GitHub Environment `private-android-signing`；按用户要求暂不加开源许可 |
| 真机 | **未真机验证**（无应用代码变更） |

## 必读（v1.0.10 Mika 式悬浮卡片验证记录）

| 项 | 内容 |
| --- | --- |
| 日期（UTC+8） | 2026-12-06 |
| 更新人 | Grok Build 云端代理 |
| 测试结果 | 云端：`:app:testDebugUnitTest`（含 Paparazzi 浮层截图、`AssistVoiceLoopTest`）、`:app:assembleDebug`；PR CI build |
| 来源 | 老板反馈 v1.0.9 浮层「全屏太丑」；按 Mika Fork 真机底部白卡（orb/挂断/自动/消息 pill）对齐，透底 AssistActivity，保留 v1.0.9 语音循环与 v1.0.8 TTS/MCP 行为 |
| 真机 | **未真机验证** |

## 必读（v1.0.9 悬浮助手浮层验证记录）

| 项 | 内容 |
| --- | --- |
| 日期（UTC+8） | 2026-12-06 |
| 更新人 | Grok Build 云端代理 |
| 测试结果 | 云端：`:app:testDebugUnitTest`（含 `AssistVoiceLoopTest`）、`:app:assembleDebug`；PR CI build + 单测 |
| 来源 | 老板反馈悬浮窗透底叠主页、布局重叠；独立 Assist 任务 + 不透明浮层 + 800ms 说完自动发送 + 播报后续听 3s 无语音退出 |
| 真机 | **未真机验证** |

## 必读（TTS + 控灯假成功修复验证记录）

| 项 | 内容 |
| --- | --- |
| 日期（UTC+8） | 2026-12-06 |
| 更新人 | Grok Build 云端代理 |
| 测试结果 | 云端：`:core:voice:test`、`:core:mcp:test`、`:app:testDebugUnitTest`（TTS drain 单测；`McpToolPayloadInspectorTest`、`LlmDeviceControlPolicyTest`、`AqaraMcpLlmBridgeTest`）；PR CI 全量 build + 单测 |
| 来源 | 老板 v1.0.7 反馈：① TTS 读几字就停；② 说「关灯」模型称已关但灯未关（MCP 业务错误被当成功 + 未调工具可说成功） |
| 真机 | **未真机验证** |

## 必读（v1.0.7 验证记录）

| 项 | 内容 |
| --- | --- |
| 日期（UTC+8） | 2026-12-06 |
| 更新人 | Grok Build 云端代理 |
| 测试结果 | 云端：`:app:testDebugUnitTest`、`:core:voice:test`、`:app:lintRelease`；**Android 35 emulator launch**（见 PR CI） |
| 模拟器已验证 | 应用冷启动；V3 导航；自定义 MCP 单卡片保存；语音通话界面截图；ASR **101 握手**（MockWebServer 单元测试） |
| 来源 | v1.0.7：修复 v1.0.6 ASR 101 回归、VoiceHost 完成态、第三方 MCP UI/Exa 去重 |
| 真机 | **代码已写完，未真机验证** |

## 必读（v1.0.6 验证记录）

| 项 | 内容 |
| --- | --- |
| 日期（UTC+8） | 2026-12-06 |
| 更新人 | Grok Build 云端代理 |
| 测试结果 | 云端：`:app:testDebugUnitTest`、`:app:lintRelease`（见 PR CI） |
| 来源 | v1.0.6：DeepSeek 内置、Aqara MCP 全量工具、时间/日历只读、第三方 MCP 编辑修复、豆包语音通话可靠性与 UI 改版（含操作日志诊断） |
| 真机 | **代码已写完，未真机验证** |

## 应用内更新清单（公开 HTTPS）

默认清单 URL（应用内 `AppUpdateManifest.DEFAULT_MANIFEST_URL`，可在「我的 → 关于」覆盖）：

`https://raw.githubusercontent.com/yangzhanyu1994/aqara-smart-assistant-updates/main/update.json`

托管仓库：[yangzhanyu1994/aqara-smart-assistant-updates](https://github.com/yangzhanyu1994/aqara-smart-assistant-updates)（当前示例为 v1.0.1 / versionCode 3，`apkUrl` 指向该仓库 GitHub Releases）。本地字段示例见 [docs/update-manifest.example.json](docs/update-manifest.example.json)，与 `AppUpdateManifest.parse()` 一致：

```json
{
  "version": "1.0.1",
  "versionCode": 3,
  "apkUrl": "https://github.com/…/releases/download/v1.0.1/….apk",
  "sha256": "64位小写十六进制",
  "notes": "更新说明"
}
```

## 开源许可

暂未添加开源许可（按用户要求先不加）。
