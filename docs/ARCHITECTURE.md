# AI Host 工程架构
状态：2026-12-04 用户确认技术方向；实现待验证。
## 决策
Android 13+，Kotlin + Jetpack Compose，模块化 Monorepo，本地优先，可选远程执行节点，官方 MCP Kotlin SDK，原生 Agent Skills Runtime，V3 烟灰玻璃与 AGSL 动态流光。
Aqara 是首个 provider，不是 Host 的边界。手动控制直接走工具调度，不依赖 LLM。
## 模块与依赖
app -> feature / designsystem -> core contracts；provider 实现 contracts；Host 不依赖 UI 或具体厂商。初期仅 app 和纯 Kotlin core:host，后续按功能拆分 core:mcp、skills、llm、voice、home、security、storage。
## MCP
独立连接配置、Streamable HTTP、认证、动态 tools/list、tools/call、取消、超时、重连、结构化错误。工具按 serverId + toolName 命名空间隔离。官方 SDK 版本与 Android 兼容性须通过集成测试后锁定。
Aqara 官方：https://github.com/aqara/aqara-mcp-server
## Skills
https://github.com/aqara/aqara-agent-skills
解析 SKILL.md 元数据，按需加载资源；导入内容视为不可信数据，限制路径、大小、网络、权限。脚本默认不执行；通过明确授权的隔离执行节点运行，不能将 Android 当作通用 Python/Shell 环境。
## 模型与语音
模型适配层统一流式事件、工具调用及取消；STT 与 TTS 独立适配。AudioRecord 采集、AudioTrack/Media3 播放候选。状态 idle/listening/thinking/executing/speaking/error；打断停止生成与播放，但已提交设备操作不可假定撤销。设备结果确认后才播报成功。
## 数据与安全
家庭/空间/设备/能力/状态采用 provider-scoped ID；状态区分缓存、待确认、已确认、失败。Room/DataStore 候选；凭证由 Keystore 支持的加密存储管理，不进入日志、仓库或模型上下文。敏感操作明确确认，限制跨服务数据共享。远程节点可选，需独立认证、加密传输和最小权限。
## UI
[Figma V3](https://www.figma.com/design/ZJfo7MB0IOY42a994XyWhP?node-id=12-102)。Compose 自定义绘制、AGSL RuntimeShader、降级静态效果；真实设备能力决定控件。验证 GPU 性能、可访问性和对比度。
## 验收
M0 CI 编译及单测；M1 MCP 发现/控制与真实状态；M2 设备 UI；M3 多模型工具调用；M4 流式语音与打断；M5 Skills 安全执行；M6 APK 真机验收。
用户已在其他应用验证 Aqara MCP 和语音服务可用；本工程尚未完成集成验证。