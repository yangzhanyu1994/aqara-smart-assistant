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

Android 优先的智能家居 AI Host v1.0.2。Kotlin + Jetpack Compose，minSdk 33。

- [架构](docs/ARCHITECTURE.md)
- [构建](docs/BUILD.md)
- [v1.0.2 发行说明](RELEASE_NOTES_v1.0.2.md)

## 必读（v1.0.2 验证记录）

| 项 | 内容 |
| --- | --- |
| 日期（UTC+8） | 2026-12-05 |
| 更新人 | Grok Build 云端代理 |
| 测试结果 | 云端 Android CI：`core:*` 与 `app:testDebugUnitTest`、`assembleDebug`；`scripts/verify-v3-android.py` 可跑部分 |
| 来源 | 老板需求 2026-12-05（自动化 + 枢纽 + 语音自动结束 + 主动智能） |
| 真机 | **未真机验证**（代理环境无真机） |

## 应用内更新清单（公开 HTTPS）

私有 GitHub Releases 无法在无 token 情况下拉取。请将如下 JSON 托管到**任意可公开访问的 HTTPS**（对象存储、GitHub Pages、Gist raw、静态站点等），并在应用「关于」中填写 URL（默认示例见 [docs/update-manifest.example.json](docs/update-manifest.example.json)）：

```json
{
  "version": "1.0.2",
  "versionCode": 4,
  "apkUrl": "https://your-cdn.example.com/aqara-smart-assistant-1.0.2.apk",
  "sha256": "64位小写十六进制，与 RELEASE 附件 .apk.sha256 一致",
  "notes": "更新说明"
}
```

推荐：国内可用 OSS/COS/R2 公网桶；海外可用 GitHub Pages 或 Cloudflare R2 公共 URL。`apkUrl` 也须 HTTPS 且无需鉴权。

## 国际化

主界面（家 / AI 聊天与通话 / 悬浮窗 / 我的设置与权限提示）支持 **简体中文** 与 **English**（`values` / `values-en`）。助手对话与 MCP 结果、部分设置子文案、设备名称仍为中文，后续可继续抽取。

