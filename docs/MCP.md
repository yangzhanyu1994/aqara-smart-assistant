# M1 通用 MCP Runtime

此分支实现的是运行时和 Android 编译验证，不自动连接家庭，也不会在启动时启用写操作。生产入口仍为占位；Debug 包单独提供 Aqara 验证入口。

- `core:mcp` 依赖 Host 工具契约；每个服务有自己的连接、凭证查询和工具缓存，工具用 `serverId + toolName` 标识。
- `SdkMcpSessionFactory` 使用官方 MCP Kotlin SDK 和 Ktor OkHttp Streamable HTTP，限定 HTTPS、禁止重定向和 POST 自动重试。Bearer Token 经内存注入，不写入代码、日志或审计。
- `McpRuntime` 限制发现页数和工具数量；默认拒绝工具调用，只有本地策略可授权。取消或超时会清理会话；已经提交的调用不能假定撤销，不自动重试结果不明的操作。
- 服务的描述、Schema 和结果均是不可信输入；SDK 0.10.0 的输入 Schema 类型覆盖常见对象字段，并非完整 JSON Schema 校验器。运行时的 MCP 成功回复不等于物理设备状态已经确认。
- Aqara 预设使用官方 [Streamable HTTP 端点](https://github.com/aqara/aqara-mcp-server)。可显式选择文档中的只读工具白名单；真实参数由 `tools/list` 读取，不能仅按文档名称拼装。
- CI 包含无真实网络的 HTTP 协议样例与 JVM 测试，不属于 Aqara 账号或家庭联调；Android 真机、账户授权、只读发现、经授权的低风险设备控制及状态回读仍是 M1 验收项。生产凭证需由设备端提供并保护，不能提交到仓库或粘贴进 PR。

## 真机只读验收

在签名检查已通过的 Android CI run 下载 `aqara-smart-assistant-debug`，解压并安装 APK。当前 Debug 包 ID 为 `com.aqaraassistant.app.m1check`，与 M0 的包名分开；每个 CI runner 的 Android Debug 证书可能不一致。生产包仍不受此后缀影响。

1. 打开单独的「Aqara MCP 验证」图标。只在手机 App 内输入 [Aqara Agent](https://agent.aqara.com/login) 的 Token 并点击「连接并发现工具」。不把 Token 发给任何人或上传到 GitHub。
2. 别切到后台。若按钮可用，分别点击「只读查询家庭／房间／设备」。只有识别出非空列表，才记作对应读数通过；成功的 MCP 回复、空列表或未知结构各自单独记录。
3. 只报告设备型号、Android 版本和四项通过或失败；不分享凭证、家庭名称、设备编号或原始响应。断开或切到后台清除会话内凭证。这个入口不会进行设备控制。

这不是最终发布；仍需使用授权的低风险设备完成可核验的控制/状态回读，才能确认 M1 完成。

### R2：发现后退出时如何复测

R2 诊断入口关闭独立 GET/SSE 监听，保留 SDK 的 Streamable HTTP POST（包括服务端对 POST 返回的 SSE）。发现和每次只读请求使用短连接，结束后释放；页面不会调用 `finish()`。运行时生产默认行为不变。真机退出根因尚无设备日志证实。

重新打开入口时，只会展示 Android 记录的安全分类码：A1（应用崩溃，可能附有阶段/模块/行号分类）、A2（原生崩溃）、A3（无响应）、A4（内存不足）。应用不保存堆栈、异常文字、Token 或家庭数据；仅 Debug 崩溃时尝试写入固定分类码及时间。如果仍退出，重开后报告分类码或「没有诊断码」即可。

### R3：兼容只读响应的封装

R2 真机能收到三项工具响应，但未识别出列表。Aqara 的[官方 MCP 工具说明](https://github.com/aqara/aqara-mcp-server)描述了返回内容的含义，未给出远程 MCP 的完整原始实例。[Aqara 开放平台设备文档](https://opendoc.aqara.com/en/docs/developmanual/apiDocument/DeviceManagement.html)示例说明部分服务使用嵌套的 `result.data`；不能据此假定真实 MCP 一定相同。

R3 在手机本地识别 MCP 的结构化内容和文本 JSON（支持多块、JSON 围栏与常见嵌套封装），并区分非空列表、空列表、服务错误及不识别。诊断如 `H-T-J` 只表示家庭工具收到 JSON 文本但没有识别到匹配列表，不包含实际键名、数量、设备号、Token 或内容。对照样例测试并非真实家庭数据验证。

### R4：真实远程响应核对

经用户授权，仅在虚拟机对 Aqara 官方端点验证工具发现和三项只读。实际家庭结果为 `outputs` 二维表格，表头是 `home name` 和 `home id`；R4 解析并验证行，不显示单元格。房间和设备在协议层返回响应，但业务层报告 `ERROR.MultiHomesNeedChoice`。这不是单纯的解析错误；必须先明确选择家庭才能继续验证。

工具发现可见 `switch_home`（参数 `home`）。文档及已发现描述未说明切换是否会影响账号的默认家庭，因此本阶段不会自动执行切换。用合成占位样例防回归，不能把尚未选定家庭的两项记作读取通过。

用户明确批准选择指定家庭后，服务报告切换成功，且后续新连接仍可读取该家庭的房间及设备表格。这说明该账号的选择至少会跨连接保留；切换前必须告知并取得明确同意。房间表头是 `position name` / `position id`；设备包含 `endpoint id`、`endpoint name`、`device name` 等。端点 ID 不自动视为任意控制工具可接受的参数，操作之前仍需动态发现相应契约和独立授权。
