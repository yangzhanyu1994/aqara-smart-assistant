# Aqara 数字助手 v1.0.7

## 版本

- `versionName` 1.0.7 · `versionCode` 9

## 修复（相对 v1.0.6）

### 语音：ASR WebSocket 握手回归

- **根因**：v1.0.6 在 `DoubaoRealtimeAsr` 的 `onOpen` 中把非 2xx 视为失败；正常握手为 **HTTP 101 Switching Protocols**，导致每次豆包实时 ASR 连接失败（并重试 2 次后报错），按住说话与语音通话均不可用。
- **修复**：`onOpen` 不再按状态码拒绝连接；401/403/429/5xx 在 `onFailure` 中根据 `response?.code` 分类。
- **VoiceHost**：恢复 `invokeOnCompletion` 安全网（`finish` 幂等，避免卡在 Listening/Processing）。
- **验证**：`:core:voice:test` 含 MockWebServer **101 握手**单测；模拟器脚本检查应用启动与通话界面截图。

### 第三方 MCP 设置

- Exa 预设改为 **鉴权 NONE**、稳定 id `exa-search`，重复添加 **幂等**；加载时按 URL+鉴权 **去重**（清理历史重复 Exa）。
- 设置页改为 **每个服务一张卡片**（名称、启用状态与最近测试结果、行内开关）；点卡片进编辑器，测试与删除在编辑器内。
- 保存不再因「测试进行中」被整段拦截。

## 验证说明

- 单元测试：`:app:testDebugUnitTest`、`:core:voice:test`（含 ASR 101 握手）。
- 模拟器 CI：`Android 35 emulator launch`（含 MCP 设置与语音通话界面截图工件）。
- **未真机验证**；真机回归仍需 owner 确认。