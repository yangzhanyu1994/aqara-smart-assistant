# Aqara 智慧助手 v1.0.2

## 新功能

- 首页入口「记忆偏好/场景/自动化」统一枢纽：场景卡片网格、记忆图谱、AI 本地场景、手机触发自动化、传感器联动自动化。
- 手机端自动化：蓝牙 / Wi‑Fi SSID / 地理围栏（LocationManager，无 GMS 强依赖）/ 定时（AlarmManager）。
- 传感器联动：WorkManager + 前台服务按可配间隔（默认 60s）轮询 Aqara 设备状态，去抖与冷却。
- 动作：控设备、执行场景、TTS 播报、系统通知。
- AI 自然语言生成规则/场景，预览确认后保存。
- 「我的」权限区可逐项申请麦克风、位置（含后台）、蓝牙、Wi‑Fi、通知等；首页右上角显示城市+区（Geocoder，高德 Key 降级）。

## 已知限制

- **未真机验证**（云端 CI / 单元测试 only）。
- 传感器轮询受后台与网络延迟影响，不适合秒级安防。
- Wi‑Fi SSID 读取需定位权限；国产机后台策略需用户手动放行。
- 地理围栏精度依赖 GPS/网络定位，无 Google Play geofencing API。
- 规则「编辑」以删除 + 重新生成为主，未提供完整表单编辑器。

## 测试

- `./gradlew :core:*:test :app:testDebugUnitTest`
- `scripts/verify-v3-android.py`（模拟器 UI 可跑部分）