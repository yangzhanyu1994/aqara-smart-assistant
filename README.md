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

Android 优先的智能家居 AI Host，原生 MCP 与 Agent Skills。Kotlin + Jetpack Compose，Android 13+，本地优先、可选远程执行节点。开源协议暂不设置。

M0 工程骨架，尚未完成构建验证或真实服务接入。

- [架构](docs/ARCHITECTURE.md)
- [构建](docs/BUILD.md)

