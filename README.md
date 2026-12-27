# DSH Lite for Android

一个最小化的 Android WebView 壳，把你自己的 DSH 私有 tailnet 入口
变成手机上一个独立的 App（独立图标、独立最近任务），
不再和浏览器里的其他标签混在一起。

**不修改** `dsh-pocket`、Caddy 或 Headscale；登录、权限、DSH Web UI 和实时同步仍全部由
现有链路负责（Tailscale/Headscale 隧道 → 本地 HTTPS 反向代理 → dsh-pocket）。

> 说明：README 已对入口域名、内部端口、包标识和签名指纹做脱敏；实际值以仓库源码、
> 本机配置和构建产物为准。

## 行为（v1.1.2）

- 可配置入口：首次启动显示配置页，输入 `https://<dsh-host>/`（仅支持 HTTPS）后保存；
  之后点右上角半透明小齿轮，或长按桌面 DSH 图标选「修改地址」，可随时修改或切换主机。
  地址保存在 App 私有 SharedPreferences，
  **源码与 APK 不内置任何真实地址**；修改地址后重新加载并保留登录 Cookie（同一主机免重登）
- 极简顶部：不再占用任何布局高度，无主机名文字、无顶部栏；只在右上角保留 26dp 半透明齿轮浮标
- 独立 App：纯 Java 单 Activity，无第三方 SDK、无统计、无后台服务、无推送
- 自适应图标：蓝紫渐变背景 + 白色终端窗口/提示符
- 持久登录：WebView 使用自己的 Cookie 容器，App 重启后保持登录；退出时 `CookieManager.flush()`
- JavaScript / DOM Storage / 数据库开启，WebSocket 正常透传
- 文件上传：接管 `<input type=file>`，用系统文件选择器（支持多选）
- 下载：`http(s)` 链接交给系统 `DownloadManager`，带上 WebView 的 Cookie，保存到系统「下载」目录
- 站外链接：非当前配置入口域名的 http(s) 链接、`mailto:`、`tel:` 交给系统浏览器/拨号等外部应用
- 返回键：先网页后退；没有历史时退到后台
- 错误页：主页面网络错误、5xx、TLS 证书错误时显示「无法连接到 DSH」+ 重试/修改地址按钮
- 安全：仅 HTTPS、禁止明文流量与混合内容、禁止 file URL 跨域访问、关闭备份

## 包信息

| 项 | 值 |
|---|---|
| applicationId | 见 `app/build.gradle`（已脱敏） |
| 应用名 | DSH |
| versionName / versionCode | `1.1.2` / `4` |
| minSdk / targetSdk / compileSdk | 26 (Android 8.0) / 34 / 35 |
| APK 体积 | ~25 KB |
| 签名证书 | CN=DSH Lite (RSA 2048, 有效期至 2036) |
| 证书 SHA-256 | 见构建产物 `verify.txt`（不在 README 记录） |

## 安装

1. 把 `dsh-lite-1.1.2.apk` 传到手机（USB / 网盘 / Taildrop / GitHub Release 均可）。
2. 在手机上允许安装未知来源应用，打开 APK 安装。
3. 确认手机上的 Tailscale 已连接（自建 Headscale + MagicDNS 能解析 `<dsh-host>`），打开 DSH App。
4. 首次会看到「配置 DSH 地址」页面，输入 `https://<dsh-host>/` 并点「连接」；
   之后会看到 dsh-pocket 的访问验证页，输入**局域网访问密码**；之后 App 记住登录状态。
   - 登录态和浏览器不共享：App 内重新登录一次即可。
   - dsh-pocket / DSH 重启后需要重新输入一次密码（与浏览器行为相同）。
   - 从 v1.0.0 升级后需要重新填一次地址（新版本不再硬编码）。

## 已知限制（v1）

- **没有锁屏/后台通知**：Android WebView 不支持 Web Push；当前 dsh-pocket 版本也没有
  Service Worker。agent 跑完/待审批的通知仍需靠现有渠道（如飞书插件）。
- 退到后台后系统可能冻结 WebView / 断开连接；回到前台 DSH 会自行重连，未恢复时点错误页「重试」。
- `blob:` / `data:` 链接的下载暂不支持（会提示），DSH 内通过 JS 生成的导出文件可能受影响。
- 没有地址栏、自动更新、相机/麦克风权限；同一时间只连接一个入口（可在设置里切换地址）。

## 构建与发布

GitHub Actions 工作流：`.github/workflows/build-apk.yml`

- 触发：`workflow_dispatch` 或推送 `v*` 标签
- 所需仓库 Secrets：
  - `DSH_SIGNING_KEY_B64`：PKCS#8 DER 私钥的 base64（单行，无换行）
  - `DSH_SIGNING_CERT_B64`：X.509 证书 PEM 的 base64（单行，无换行）
- 流程：Temurin JDK 17 + Gradle 8.11.1 → `gradle assembleRelease`（未签名）→
  `zipalign` → `apksigner sign`（v2/v3 签名）→ `apksigner verify` + `aapt2 dump badging` + SHA-256
- 产物：Artifact `dsh-lite-apk`，内含 `dsh-lite-1.1.2.apk`、`verify.txt`、`badging.txt`、`sha256.txt`

签名密钥只保存在本地 `signing/`（已 gitignore）和 GitHub Secrets 中；**私钥丢失将无法覆盖升级已安装的 App**。

## 目录

```
app/src/main/AndroidManifest.xml
app/src/main/java/.../MainActivity.java
app/src/main/res/...           # 主题、颜色、自适应图标
.github/workflows/build-apk.yml
```

## 后续可加（等实际试用反馈再定）

- 原生通知（本地通知或前台服务）/ 快捷审批
- 可配置入口地址（多主机）
- PWA manifest + Service Worker（配合现有 HTTPS 可直接用 Chrome 安装）
