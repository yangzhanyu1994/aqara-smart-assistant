# 构建与验证

使用 JDK 17、Android SDK 35 和 Build Tools 35.0.0。Gradle Wrapper 固定在 8.11.1 并校验发行包 SHA-256；不需要预装 Gradle。M1 验证组合：AGP 8.10.1、Kotlin 2.2.21、官方 MCP Kotlin SDK 0.10.0 与 Ktor 3.2.3。

```sh
./gradlew :core:host:test :core:mcp:test :app:assembleDebug
```

Windows 使用 `gradlew.bat :core:host:test :core:mcp:test :app:assembleDebug`。

本地 APK：`app/build/outputs/apk/debug/app-debug.apk`。GitHub Actions 的成功运行提供 `aqara-smart-assistant-debug` 及 `host-core-test-results` 两份产物，有效期 14 天。CI 核验 Wrapper JAR 校验和和生成 APK 的签名。

这是开发阶段的调试构建，UI 仍为占位，不能控制设备，不是 V3 实现或可正式发布的 APK。应用 ID `com.aqaraassistant.app` 为临时值，发布前确认。
