# Aqara 数字助手 v1.0.6

## 版本

- `versionName` 1.0.6 · `versionCode` 8

## 主要变更

### 内置 DeepSeek 文字模型

- 「我的 → 模型配置」始终包含内置 **DeepSeek**（`deepseek`，OpenAI 兼容，`https://api.deepseek.com/chat/completions`，默认模型 `deepseek-chat`，可改为 `deepseek-reasoner` 等）。
- 首次安装与升级后若列表中缺少 DeepSeek，会自动补种，不覆盖已有自定义配置、API Key 或当前选中模型；仍保留旧版 `deepseek` / `gemini` 凭据迁移逻辑。
- 未配置 Key 时默认选中 DeepSeek，并提示「未填写 API Key」；内置 DeepSeek 不可删除，可编辑模型名或清除 Key。
- 自定义 OpenAI 兼容 / Anthropic / Gemini 配置、切换与测试连接行为不变。

### 第三方 MCP 配置修复

- 编辑弹窗可选择 **传输**（自动 / Streamable HTTP / SSE）与 **鉴权**（无 / Bearer / 自定义 Header）；SSE 使用 `SseClientTransport`，GET 拦截仅用于 Streamable HTTP。
- URL/Header 即时校验（中文错误），无效时禁用保存；删除带确认；凭据支持「已保存，留空保持不变」、显示/隐藏与清除。
- 保存后自动 **测试连接 + tools/list**，在弹窗内展示结果与工具开关；列表行显示 **已启用/已停用** 与最近测试结果。

### 系统时间与日历（只读）

- 本地工具 **`get_current_time`**：返回时区、24 小时制时间、中文星期、Unix 毫秒、工作日/周末；每轮对话 system prompt 注入当前本地时间，便于解析「明天、下周三、半小时后」。
- 本地只读工具 **`read_calendar_events`** / **`list_calendars`**：通过 `CalendarContract.Instances` 查询日程（默认今天起 7 天），支持关键词与日历 ID 过滤；描述截断，不写日历。
- 新增 **`READ_CALENDAR`** 权限声明；「我的 → 权限与授权」展示状态、可请求授权，永久拒绝时跳转系统设置；未授权时工具返回明确提示。

### 豆包实时语音通话（可靠性与界面）

- 按失败原因展示中文状态（没听清、网络断开、鉴权失败、服务繁忙、模型/设备失败等）；仅真实传输故障显示「连接异常」并提供「重连」。
- ASR WebSocket 建连与 TTS SSE 对瞬断自动重试（最多 2 次退避）；共享 `OkHttpClient` 连接池；TTS 读超时放宽且不计入 LLM 耗时。
- TTS 失败时仍保留文字回复并写入对话；用户打断/取消不再误判为连接异常。
- 失败摘要写入 logcat（`AqaraVoiceCall`）与本地 `OperationLogStore`（`VOICE_DIAGNOSTIC`，可供 `read_local_operation_log` 查询）。
- 通话页 UI：顶栏「语音通话」+ 模型/MCP 状态芯片、居中大 Orb、实时字幕、可折叠带顶部渐隐的对话记录、底部圆形开始/挂断与静音/键盘入口（≥48dp 触控）。

### Aqara 官方 MCP 全量暴露给 LLM

- 对话与语音助手在已配置 Aqara Token 时，通过 `tools/list` 动态发现官方 MCP 工具，以 `aqara__<工具名>` 注入模型（含设备/场景/自动化日志与历史类只读工具）。
- 工具调用经 `McpRuntime` + `SdkMcpSessionFactory` 路由到 `https://agent.aqara.com/open/mcp`；若服务端暴露 resources，额外提供 `aqara__list_mcp_resources` / `aqara__read_mcp_resource`。
- 新增只读本地工具 `read_local_operation_log`（`OperationLogStore` 主动操作记录）。
- 保留原有本地智能家居工具与第三方 Custom MCP；大结果截断并提示；合并注入时优先保留本地与 Aqara 工具。
- **文档/catalog 参考**（云端代理无法稳定访问真机 Token，以下来自代码常量 `AqaraMcp.documentedOfficialToolNames`，运行时以 `tools/list` 为准）：
  - `all_homes_inquiry`, `switch_home`
  - `position_base_inquiry`
  - `device_base_inquiry`, `device_status_inquiry`, `device_status_control`, `fuzzy_device_batch_control`
  - `device_log_inquiry`, `device_firmware_inquiry`, `device_firmware_upgrade`
  - `scene_base_inquiry`, `scene_run`, `scene_execution_history_inquiry`
  - `shortcut_base_inquiry`
  - `automation_base_inquiry`, `automation_enable_disable`, `automation_execution_history_inquiry`

## 验证说明

- 单元测试：`:app:testDebugUnitTest`、`:core:voice:test`（含语音失败分类、传输重试策略、VoiceHost TTS 降级完成）。
- **代码已写完，未真机验证。**