# Android 发布

工作流 **Private Android release**（文件名仍为 `private-release.yml`）只允许手动从本仓库 `main` 分支当前提交启动。它不会因合并、普通 CI 通过或定时任务而发布。发布目标为本仓库的 GitHub Releases。本仓库已公开，但暂不增设开源许可证，也不发布到应用商店。签名密钥只存放在 GitHub Environment `private-android-signing` 中，不得写入仓库、验收记录、聊天、日志或 Release。

## 首次配置（仓库管理员）

1. 在 **Settings → Environments** 手动创建 `private-android-signing`，将允许部署的分支限定为 `main`，且不允许任何标签。若 GitHub 方案支持 required reviewers，则启用它并禁止自审。签名密钥只放在该 Environment 的 secrets / variables 中，不要改用仓库级明文密钥，也不要提交进 Git。参见 [GitHub 环境配置](https://docs.github.com/en/actions/how-tos/deploy/configure-and-manage-deployments/manage-environments)。
2. 将**项目专用**的 Android 签名密钥保存在安全的独立存储中；同一个应用 ID 的后续 APK 应使用同一签名证书。不要使用 Android 调试密钥，也不要用个人 GitHub Token。仅在该 Environment 配置以下 secrets：`PRIVATE_ANDROID_KEYSTORE_B64`（签名库文件的 Base64）、`PRIVATE_ANDROID_STORE_PASSWORD`、`PRIVATE_ANDROID_KEY_ALIAS`、`PRIVATE_ANDROID_KEY_PASSWORD`。不要把密钥或口令写进仓库、验收记录、聊天、日志或 Release。
3. 将 `PRIVATE_ANDROID_SIGNER_SHA256` 配置为该 Environment 的 variable，值为独立核对过的项目签名证书 SHA-256 指纹（64 位十六进制，不带冒号）。这是证书指纹，不是 APK 的文件哈希。签名配置未启用时，Gradle 默认不会为 release 变体用调试密钥签名。

## 每次发版：先验收，再运行

1. 核对候选版本在 Android 13 及以上的目标设备，并逐项确认该版设计验收范围（当前以已确认的 V3 设计稿及项目约定为准）。记录设计稿版本、检查结果和仍未关闭的阻塞项。测试通过不是设计验收。若有阻塞项、缺少明确同意，或验收以后 `main` 已变更，不运行发布。
2. 由仓库所有者或其授权操作方在本仓库的 **Issue 评论**中记录逐项验收证据。评论随公开仓库可见，禁止写入密钥、口令或个人敏感信息。除实际检查结果外，单独一行写出 `DESIGN ACCEPTED <main 完整提交 SHA> v<versionName> versionCode=<versionCode> signerSHA256=<小写证书SHA-256指纹>`。这是格式，不代表任何现有版本已验收。评论须由仓库所有者、成员、协作者或已安装的 GitHub App 创建，链接须为 `https://github.com/<owner>/<repo>/issues/<number>#issuecomment-<id>`。工作流在签名和发布前读取评论，核对提交、版本、版本号以及签名证书指纹。无法读取证据、证据不匹配或验收未完成时不发版；不要求仓库所有者为已授权的操作再写一次评论。
3. 在 **Actions → Private Android release → Run workflow** 选择 `main`，填写 Android `versionName`、`versionCode` 和评论链接，最后勾选 **design_accepted**。发布前为后续 Android 升级递增 `versionCode`，不要重用原有标签。工作流会核对打包后 APK 的实际版本、应用 ID、最低 SDK、非调试状态、签名和校验值，并在写入标签前及发布草稿前再次检查候选提交仍为 `main` HEAD。
4. 成功后可在本仓库 Release 附件中下载 `aqara-smart-assistant-v<versionName>.apk` 及同名 `.sha256` 文件。在同一目录运行 `sha256sum -c aqara-smart-assistant-v<versionName>.apk.sha256`；如需独立核验项目签名，运行 [`apksigner verify --verbose --print-certs`](https://developer.android.com/tools/apksigner) 并对照受信的项目证书指纹。不要分享签名密钥、口令或访问凭据。

## 失败与恢复

- 检查、测试、签名或校验失败时，不会进入发布。发布 job 仅接收本次运行的两个已验证附件；临时工作流附件保留 1 天。
- 预先存在的标签会阻止发布；脚本不会覆盖历史标签或 Release。若创建标签后附件上传或发布失败，可能留下标签和未公开的 Release 草稿。先检查该次运行、标签、草稿和附件状态；不得盲目重跑、移除或覆盖已发布的记录。授权维护者确认无已发布版本后才可处理遗留草稿/标签，或通过新的版本走完整验收。需要重试且没有遗留状态时，从 `main` 重新手动运行。
- 验收撤回时更新或删除对应评论中的验收行；如有运行正在等待或执行，同时取消该次运行。后续发版需要新的验收记录，不沿用旧记录。

实现参考：[Actions 工作流语法](https://docs.github.com/en/actions/reference/workflows-and-actions/workflow-syntax)、[`gh release create`](https://cli.github.com/manual/gh_release_create)。
