# Aqara 智慧助手

基于多模型 API、MCP、实时语音识别与豆包流式语音合成的 AI 智能家居控制应用。

## 项目范围

- 通过 API 接入多种大模型，理解智能家居控制意图。
- 通过 MCP 接入智能家居设备与控制能力。
- 支持实时语音识别，将语音转为文字。
- 支持豆包流式语音合成与播报。

## 视觉基准

采用已确认的 [Figma V3 设计稿](https://www.figma.com/design/ZJfo7MB0IOY42a994XyWhP?node-id=12-102)：烟灰玻璃、沉浸式空间、立体设备材质与 Gemini 式动态流光。

## 当前状态

Android 优先的智能家居 AI Host v1.0.4。Kotlin + Jetpack Compose，minSdk 33。

- [架构](docs/ARCHITECTURE.md)
- [构建](docs/BUILD.md)
- [v1.0.4 发行说明](RELEASE_NOTES_v1.0.4.md)
- [v1.0.3 发行说明](RELEASE_NOTES_v1.0.3.md)
- [v1.0.2 发行说明](RELEASE_NOTES_v1.0.2.md)

## 必读（v1.0.4 验证记录）

| 项 | 内容 |
| --- | --- |
| 日期（UTC+8） | 2026-12-05 |
| 更新人 | Grok Build 云端代理 |
| 测试结果 | 本地/云端：`:app:assembleDebug`、`:app:lintRelease`、`:app:testDebugUnitTest` |
| 来源 | 老板需求 v1.0.4（米家式全屏自动化编辑器、列表开关、执行一次、v1.0.3 规则运行时复用） |
| 真机 | **未真机验证**（代理环境无真机/无模拟器截图 artifact） |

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

**网络说明**：GitHub `raw` 与 Releases 下载在中国大陆无代理时可能超时或失败。应用对**清单拉取失败**静默处理（不弹横幅）；**安装包下载失败**会在「关于」提示可重试，不会崩溃。若需更稳的交付，可将同格式 JSON 与 APK 放到 OSS/COS/R2 等公网 HTTPS，并在应用中改填该 URL。

## 国际化

主界面（家 / AI 聊天与通话 / 悬浮窗 / 我的设置与权限提示）支持 **简体中文** 与 **English**（`values` / `values-en`）。助手对话与 MCP 结果、部分设置子文案、设备名称仍为中文，后续可继续抽取。

