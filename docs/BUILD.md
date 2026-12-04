# Build
JDK 17、Android SDK 35、Gradle 8.9。安装 SDK 后运行 gradle :core:host:test :app:assembleDebug。
初始版本采用已知兼容的 AGP 8.7.3 / Kotlin 2.0.21 组合，非最新版本；待 CI 验证后再评估升级。当前未生成 Gradle Wrapper（后续在可信 Gradle 环境执行 gradle wrapper --gradle-version 8.9 并提交）。应用 ID com.aqaraassistant.app 为临时值，发布前确认。当前 UI 仅启动占位，不是 V3 实现。