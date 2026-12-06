# Aqara 数字助手 v1.0.6

## 版本

- `versionName` 1.0.6 · `versionCode` 8

## 主要变更

### 内置 DeepSeek 文字模型

- 「我的 → 模型配置」始终包含内置 **DeepSeek**（`deepseek`，OpenAI 兼容，`https://api.deepseek.com/chat/completions`，默认模型 `deepseek-chat`，可改为 `deepseek-reasoner` 等）。
- 首次安装与升级后若列表中缺少 DeepSeek，会自动补种，不覆盖已有自定义配置、API Key 或当前选中模型；仍保留旧版 `deepseek` / `gemini` 凭据迁移逻辑。
- 未配置 Key 时默认选中 DeepSeek，并提示「未填写 API Key」；内置 DeepSeek 不可删除，可编辑模型名或清除 Key。
- 自定义 OpenAI 兼容 / Anthropic / Gemini 配置、切换与测试连接行为不变。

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

- 单元测试：`:app:testDebugUnitTest`（含 DeepSeek 补种与 Aqara MCP 桥接测试）。
- **代码已写完，未真机验证。**