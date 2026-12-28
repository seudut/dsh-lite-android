# DSH Lite for Android

一个最小化的 Android WebView 壳：把电脑上的 **DeepSeek Harness（DSH）+ [dsh-pocket](https://github.com/shaobeichen/dsh-pocket)** 提供的手机访问入口，变成 Android 上一个独立的 App（独立图标、独立最近任务、独立 Cookie 会话），不再和浏览器里的其他标签页混在一起。

> 本 App **不是**独立的 DSH 客户端，不包含模型、Agent 或任何服务器端能力；它只负责在 WebView 中加载你已配置好的 dsh-pocket HTTPS 入口，并补齐独立 App 的体验。

```
电脑：DSH + dsh-pocket（鉴权 / 反向代理 / 移动端适配）
        │  你自行配置的 HTTPS 入口（例如 Tailscale / Headscale tailnet 内的反向代理）
        ▼
手机：DSH Lite App（纯 WebView 容器）
```

> 文档中的 `<dsh-host>`、`<dsh-url>` 等均为占位符；真实入口域名、端口与签名指纹不写入 README。

## 与 dsh-pocket 如何配合

- **dsh-pocket** 负责电脑端：在 DSH 进程内起本机反向代理、处理 Host/Origin 改写、访问密码与登录态、WebSocket 同步、移动端布局适配。
- **DSH Lite** 负责手机端：只做 WebView 容器，加载 dsh-pocket 暴露出来的 HTTPS 页面；页面里看到的仍是完整的 DSH 界面。
- 本 App **不修改** `dsh-pocket`、DSH、Caddy 或 Headscale；登录、权限、实时同步全部由现有链路负责。
- 前提：

  1. 电脑端 DSH 已安装并启用 `dsh-pocket` 插件；
  2. 手机能访问 dsh-pocket 的 HTTPS 入口（同一局域网直连，或通过 Tailscale / 自建 Headscale 连入 tailnet 后经反向代理访问）；
  3. HTTPS 证书被 Android 信任（WebView 遇到证书错误会直接停止加载并提示）。

- 登录态说明：
  - App 内的 Cookie 与浏览器不共享，首次需要在 App 内输入一次 dsh-pocket 的访问密码；
  - 之后只要 dsh-pocket / DSH 进程不重启，App 会保持登录；
  - 超过 1 天没有打开 DSH Lite，App 会在下次启动时清除本地登录 Cookie，需要重新输入访问密码（空闲过期；打开 App 即视为一次交互并续期）；
  - 强制停止（force-stop）DSH Lite 后再打开，也会立即清除本地登录 Cookie 并要求重新输入访问密码；
  - dsh-pocket / DSH 重启后需要重新输入一次（与浏览器行为相同）。

## 功能

- **零浮标界面**：没有顶部栏、没有主机名文字、没有悬浮按钮，WebView 占满全部可用区域。
- **锁定竖屏**：主界面固定为竖屏，不随手机旋转切换为横屏。
- **系统栏跟随主题**：状态栏 / 导航栏颜色跟随 DSH 页面背景（浅色 / 深色模式自动同步），深浅色图标自动切换，看起来更像全屏。
- **深色模式键盘过渡**：根布局与窗口背景同步主题色，软键盘弹出 / 收起时不再闪出白色区域。
- **冷启动无白闪**：记住上次页面主题色并在启动瞬间应用；冷启动窗口 / Android 12+ 闪屏使用深色底，避免从后台杀掉后重开时顶部闪白。
- **登录页 / DSH 页分开识别**：dsh-pocket 密码页（检测登录表单）固定使用浅色系统栏；DSH 页按主题色设置（深色立即应用，浅色连续 4 次采样一致才应用，忽略启动过渡期间的瞬时浅色）。force-stop / 空闲过期清 Cookie 后立即切到浅色登录页配色；登录成功后若已记住 DSH 主题色则在跳转时立即套用；此外从 `onPageStarted` 起每 100ms 注入一次探测脚本直到页面加载完成，深色页面 DOM 一出现就切换系统栏。透明背景（`rgba(0,0,0,0)` / `transparent`）会被忽略；若背景暂时透明但 `html color-scheme` 或 `body[data-ds-dark-theme]` 已表明是深色，则使用 DSH 深色画布色 `#151517`。
- **1 天空闲过期**：记录最后一次打开/使用时间；超过 24 小时未打开 App，下次启动时清空 WebView 中 dsh-pocket 的登录 Cookie（含 `dsh_pocket_token`）并回到访问验证页，需要重新输入 dsh-pocket 密码。打开 App 本身就算一次交互并会续期；App 在前台时每分钟续期一次。该超时只作用于 DSH Lite 的本地 Cookie，不修改 dsh-pocket 服务端（服务端 Cookie 仍为 30 天有效期）。
- **强制停止即过期**：Android 11+ 会记录上一次进程退出原因；如果上次是用户强制停止（Settings / adb 的 force-stop，`ApplicationExitInfo` 的 `REASON_USER_REQUESTED`），下次打开时同样立即清除本地登录 Cookie 并要求重新输入密码，不必等 24 小时。正常返回退出、切后台、系统内存回收、应用升级（`PACKAGE_UPDATED`）不触发此项，仍按 1 天空闲规则处理。
- **可配置入口地址**：
  - 首次启动显示配置页，输入 `https://<dsh-host>/`（只接受合法的 HTTPS 地址）后保存；
  - 之后可**长按桌面 DSH 图标 → 「修改地址」**，或在连接失败页点「修改地址」；
  - 地址保存在 App 私有 SharedPreferences，**源码与 APK 都不内置任何真实地址**；
  - 修改地址后会重新加载；同一主机免重登，换主机时新主机需要重新登录。
- **自适应图标**：蓝紫渐变背景 + 白色终端窗口 / 提示符。
- 独立 App：纯 Java 单 Activity，无第三方 SDK、无统计、无后台服务、无推送。
- 持久登录：WebView 使用自己的 Cookie 容器，App 重启后保持登录；退出时 `CookieManager.flush()`。
- 完整 Web 能力：JavaScript / DOM Storage / 数据库开启，WebSocket 正常透传。
- 文件上传：接管 `<input type=file>`，调用系统文件选择器（支持多选）。
- 文件下载：`http(s)` 链接交给系统 `DownloadManager`，自动带上 WebView Cookie，保存到系统「下载」目录。
- 站外链接：非当前入口域名的 http(s) 链接、`mailto:`、`tel:` 交给系统浏览器 / 拨号等外部应用。
- 返回键：先网页后退；没有网页历史时退到后台。
- 错误页：主页面网络错误、5xx、TLS 证书错误时显示「无法连接到 DSH」+「重试」/「修改地址」按钮。
- 安全：仅 HTTPS、禁止明文流量与混合内容、禁止 file URL 跨域访问、关闭备份。

## 安装与使用

### 1. 电脑端准备（dsh-pocket）

1. 在电脑上的 DSH 中安装并启用 `dsh-pocket`，按插件设置页完成手机访问配置（局域网或公网/tailnet 入口、访问密码等）。
2. 拿到一个**手机可访问的 HTTPS 地址**，例如通过你自己的反向代理/Tailscale Serve 把 dsh-pocket 入口发布为 `https://<dsh-host>/`。本 App 只接受 `https://`。

### 2. 手机端安装

1. 把构建出的 `dsh-lite-<version>.apk`（或 [GitHub Releases](https://github.com/seudut/dsh-lite-android/releases) 中的正式版）传到手机（USB / 网盘 / Taildrop 均可）。
2. 允许安装未知来源应用后打开 APK 安装；应用名为 **DSH**。
3. 确认手机已经连上对应的局域网，或打开 Tailscale 并连入同一 tailnet（自建 Headscale 需 MagicDNS 能解析 `<dsh-host>`）。

### 3. 首次打开

1. 打开 DSH App，会看到「配置 DSH 地址」页面；
2. 输入你的 dsh-pocket HTTPS 入口 `https://<dsh-host>/`，点「连接」；
3. 页面加载出 dsh-pocket 的访问验证页后，输入**访问密码**（局域网访问密码或你配置的密码）；
4. 登录成功后进入 DSH 主界面，之后 App 会记住地址与登录态。

### 4. 修改地址

- **长按桌面上的 DSH 图标 → 修改地址**；
- 或在连接失败页点「修改地址」；
- 输入新的 `https://` 地址并保存，App 会立即重新加载。

> 部分安卓桌面需要 App 至少启动过一次才显示长按快捷方式；如果桌面没有显示，可先用连接失败页的入口。

### 5. 升级

- 直接覆盖安装新版本 APK（与旧版使用同一签名，数据保留）。
- 从 v1.0.0 升级到 v2.x 需要重新填一次地址（v1.0.0 使用硬编码地址）；从 v1.1.x 升级无需重新配置。
- 同一时间只保存一个入口地址。
- 超过 1 天没有打开 App：再次打开时会提示「超过 1 天未使用，请重新输入访问密码」，并回到 dsh-pocket 验证页。

### 6. HyperOS / MIUI 建议

- 「设置 → 应用 → DSH → 省电策略」设为**无限制**，并视需要打开「自启动」，减少切到后台后 WebView 被冻结或断连。
- 本 App 没有常驻前台服务，锁屏通知也不支持（见下方限制）。

## 包信息

| 项 | 值 |
|---|---|
| 应用名 | DSH |
| 版本号 | 由 Git 标签与提交数自动生成（见「构建与发布」） |
| minSdk / targetSdk / compileSdk | 26 (Android 8.0) / 34 / 35 |
| APK 体积 | ~29 KB |
| applicationId | 见 `app/build.gradle` |
| 签名证书 | CN=DSH Lite (RSA 2048, 有效期至 2036) |
| 证书 SHA-256 | 见构建产物 `verify.txt`（不在 README 记录） |

## 已知限制

- **没有锁屏/后台通知**：Android WebView 不支持 Web Push，dsh-pocket 当前版本也没有 Service Worker；agent 跑完或待审批的通知需走现有渠道（例如飞书插件）。
- 退到后台后系统可能冻结 WebView / 断开连接；回到前台 DSH 会自行重连，未恢复时点错误页「重试」。
- `blob:` / `data:` 链接的下载暂不支持（会提示），DSH 内通过 JS 生成的导出文件可能受影响。
- 没有地址栏、自动更新、相机 / 麦克风权限；同一时间只连接一个入口。
- 完全依赖 dsh-pocket 的网页：dsh-pocket 未启用、入口不可达或证书不被信任时无法使用。

## 构建与发布

版本号不写进源码，构建时由 Git 自动推导：

- `versionName`：当前提交干净且正好位于 `vX.Y.Z` 标签上时为 `X.Y.Z`；否则为 `<最近标签>-dev.<距标签提交数>+<短 SHA>`（工作区有改动时追加 `.dirty`）。
- `versionCode`：`git rev-list --count HEAD`，每次提交自动递增，保证新构建可以覆盖安装旧版本。
- 构建需要完整 Git 历史和标签（CI 使用 `fetch-depth: 0`）；没有 Git 元数据时可用 `-PversionNameOverride=... -PversionCodeOverride=...` 手动指定。

### 测试构建（中间版本）

- 触发：在 Actions 里手动运行 `build-apk`（可填分支 / 标签 / 提交，默认 `main`），或在本地执行 `gradle assembleRelease` 后自行签名。
- 产物：`dsh-lite-<versionName>.apk`，例如 `dsh-lite-2.2.5-dev.1+468103a.apk`；上传为 Actions Artifact `dsh-lite-apk-<versionName>`，包含 APK、`verify.txt`、`badging.txt`、`sha256.txt`、`version.txt`。
- 不打标签、不创建 GitHub Release；与正式版使用同一 `applicationId` 和签名，只要 `versionCode` 不低于手机已装版本即可直接覆盖安装。

### 正式发布

1. 确认待发布提交就是 `main` 的最新提交，并且已经用测试包在手机上验证过。
2. 打 annotated tag 并推送：

   ```bash
   git tag -a v2.3.0 -m "v2.3.0"
   git push origin v2.3.0
   ```

3. 工作流自动校验标签（必须匹配 `vX.Y.Z` 且指向 `main` 顶端）、构建、签名，并创建 GitHub Release；附件为 `dsh-lite-2.3.0.apk`、`verify.txt`、`badging.txt`、`sha256.txt`、`version.txt`。
4. 不需要版本号提交，也不在普通提交信息中附加版本号。

更新日志与正式安装包见 [GitHub Releases](https://github.com/seudut/dsh-lite-android/releases)。

GitHub Actions 工作流：`.github/workflows/build-apk.yml`

- 所需仓库 Secrets：
  - `DSH_SIGNING_KEY_B64`：PKCS#8 DER 私钥的 base64（单行，无换行）
  - `DSH_SIGNING_CERT_B64`：X.509 证书 PEM 的 base64（单行，无换行）
- 流程：Temurin JDK 17 + Gradle 8.11.1 → `gradle assembleRelease`（未签名）→ `zipalign` → `apksigner sign`（v2/v3 签名）→ `apksigner verify` + `aapt2 dump badging` + SHA-256

签名密钥只在本地 `signing/`（已 gitignore）和 GitHub Secrets 中，并另行做了加密离线备份；**私钥丢失将无法覆盖升级已安装的 App**。

## 目录

```
app/src/main/AndroidManifest.xml
app/src/main/java/.../MainActivity.java     # 单 Activity：WebView、配置页、错误页、文件选择/下载
app/src/main/res/xml/shortcuts.xml         # 长按桌面图标的「修改地址」快捷方式
app/src/main/res/drawable/                 # 自适应图标、设置图标
app/src/main/res/values/                   # 主题、颜色、文案
.github/workflows/build-apk.yml            # 构建签名测试包；标签推送时发布 GitHub Release
```

## 版本记录

版本号与更新日志以 Git 标签和 [GitHub Releases](https://github.com/seudut/dsh-lite-android/releases) 为准，不再在 README 中逐版本维护。

[![](https://img.shields.io/badge/powered_by-dsh-4D6BFE?style=flat-square&logo=deepseek&logoColor=white)](https://github.com/deepseek-ai/deepseek-harness)
