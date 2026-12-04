# Android 语音适配准备

- Android 13+ 优先使用本机语音识别，显式用户操作和麦克风权限是前置条件。设备未安装或不支持本机识别时，视为不可用；不自动改用网络识别。
- 豆包适配器使用官方 [V3 POST SSE](https://docs.volcengine.com/docs/doubao-voice/http-chunked-sse-unidirectional-streaming-v3?lang=en) 的新控制台 API Key 与授权音色。测试为合成传输结果；未使用真实凭证。当前请求 PCM 24kHz；接入播放器前还需从官方资料或真实预验确认位深、声道和字节序。
- 本分支仅放置适配器与测试，不在主界面启动麦克风或外部语音服务。未完成全双工、可中断播放或真机验收。
