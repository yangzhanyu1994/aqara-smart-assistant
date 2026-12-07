# Aqara 数字助手 v1.1.0（MiniCPM S2）部署与真机运行手册

> **验证边界说明**：本手册中的编译工具链、APK 体积及 SHA-256 均在本机实际执行核验；涉及三星 W25 真机导入权重、实机推理与真实家庭设备联调的步骤目前处于**真机未验证**状态，需连接目标设备后按以下步骤实测记录。

---

## 1. 本地编译环境要求

1. **JDK**：OpenJDK 17（例如 `JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home`）
2. **Android SDK 组件**（`$ANDROID_HOME`，本机验证路径 `/Users/myworkspace/Library/Android/sdk`）：
   - `platforms;android-35`（`compileSdk = 35`、`targetSdk = 35`、`minSdk = 33`）
   - `build-tools;35.0.0`
   - `ndk;27.3.13750724`
   - `cmake;3.22.1`
3. **`llama.cpp` 上游源码**：
   - Gradle 任务 `:core:local-llm:prepareLlamaCppSource` 会自动拉取并解压 `ggml-org/llama.cpp` Tag `b13043` 至 `core/local-llm/.llama-cpp/b13043`（该目录已加入 `.gitignore`，不随仓库提交）。

---

## 2. 一键验证与 APK 构建

在仓库根目录执行：

```bash
# 1. 校验 20 项必需 Manifest 权限未被破坏
python3 scripts/check-android-manifest-permissions.py

# 2. 全量单元测试、Paparazzi 截图基线、Lint 与双版本 APK 构建
./gradlew --no-daemon \
  :core:host:test :core:mcp:test :core:llm:test :core:agent:test \
  :core:local-llm:testDebugUnitTest :core:voice:test :core:skills:test \
  :app:testDebugUnitTest :app:lintRelease :app:assembleDebug :app:assembleRelease \
  --console=plain
```

### 2.1 本机已核实构建产物

- **Debug APK**（`app/build/outputs/apk/debug/app-debug.apk`）：
  - 大小：`88,847,435` 字节
  - SHA-256：`ad4564f4cdd5c0e73c731db723e3434169947559bfa271e6d0bb9867cd216d3f`
  - `apksigner verify --verbose`：通过 APK Signature Scheme v2
- **Release Unsigned APK**（`app/build/outputs/apk/release/app-release-unsigned.apk`）：
  - 大小：`70,614,443` 字节
  - SHA-256：`3960b0e8cf8c919369a261dc7c5d9785d8b70e0e25b681beb91fd54639f9fc4b`
- **APK 内部原生库与权重检查**：
  - `lib/arm64-v8a/libminicpm_llama.so`：`5,161,760` B
  - `lib/x86_64/libminicpm_llama.so`：`5,774,024` B
  - `.gguf` 文件数量：`0`（权重不随 APK 分发）

---

## 3. 预置 MiniCPM 模型目录与准备方式

`MiniCpmModelCatalog`（`core/local-llm/.../MiniCpmModelCatalog.kt`）内置以下三款模型规格（全部基于 Apache-2.0 许可）：

| 模型 ID | 展示名称 | GGUF 文件名 | 文件字节数 | 最低内存 / 存储建议 | 工具调用 / 视觉 |
| --- | --- | --- | --- | --- | --- |
| `minicpm5-2b-q4km` | `MiniCPM5-2B (Q4_K_M)`（推荐） | `MiniCPM5-2B-Q4_K_M.gguf` | `1,561,318,368` B | `4096 MB` / `2048 MB` | 工具：是 / 视觉：否 |
| `minicpm5-1b-q4km` | `MiniCPM5-1B (Q4_K_M)` | `MiniCPM5-1B-Q4_K_M.gguf` | `688,065,920` B | `2560 MB` / `1024 MB` | 工具：是 / 视觉：否 |
| `minicpm-v-4.7-1b-q4km` | `MiniCPM-V-4.7-1B (Q4_K_M)` | `MiniCPM-V-4_7-1B-Q4_K_M.gguf` | `672,003,680` B | `3072 MB` / `1200 MB` | 工具：否 / 视觉：是 |

模型获取支持两种合法通道：
1. **应用内在线下载**：进入「我的 → 模型配置 → MiniCPM 端侧模型」，默认支持 HuggingFace 原站与 `hf-mirror.com` 镜像切换下载，自动完成断点/临时文件写入与 GGUF 魔数校验。
2. **本地 SAF 导入**：若比赛现场无外网或需离线部署，可将本地准备好的 `.gguf` 文件推送至手机 `Download` 目录，通过设置页「导入本地 `.gguf` 模型」选择器导入：
   ```bash
   adb push MiniCPM5-2B-Q4_K_M.gguf /sdcard/Download/
   ```

---

## 4. 三星 W25 真机安装与端侧闭环验收流程（待真机实测）

1. **安装 Debug APK**：
   ```bash
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```
2. **配置运行模式与设备**：
   - 打开「我的 → 模型配置」，切换运行模式为 **端侧模式（`ON_DEVICE`）**。
   - 下载或导入 `MiniCPM5-2B (Q4_K_M)` 并点击「加载模型」，确认状态展示模型已就绪。
   - 保持 Aqara MCP 登录或有效 Token（仅端侧不发请求至云端大模型，保留 MCP 设备控制链路）。
3. **验证端侧三项核心能力**：
   - **纯端侧闭环**：断掉云端 LLM API Key，下达「检查客厅主灯状态，如果开着就关掉」，观察工具执行轨迹先查后控再回读确认。
   - **禁止静默回退**：卸载本地模型后在端侧模式下提问，确认应用直接提示先加载本地模型，绝不走云端 API。
   - **高风险二次确认**：在任意模式下尝试解锁门锁、解除安防或升级固件，确认系统弹出人工确认弹窗，拒绝时不执行底层写入。
4. **性能采集建议**：
   - 执行场景时同时查看底部悬浮卡片状态条及 `adb logcat -s LocalMiniCpmGateway minicpm_jni` 记录真实 TTFT（首 Token 延迟）、生成速率（tok/s）及峰值 PSS 内存（`adb shell dumpsys meminfo com.aqaraassistant.app.m1check`）。
