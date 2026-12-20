# Tor Bridge Manager / Tor 桥管理器

给 **InviZible Pro** 用的 Tor 桥图形工具，以及一个可选的 KernelSU / Magisk 自动守护模块。

- **App**：从 Tor Moat 拉取 obfs4 / webtunnel 桥，4 秒 TCP 测速、排序、导入 InviZible、一键启用；
- **模块**：开机后在后台定时拉桥，并在 Tor 不通时逐条尝试候选桥、自动切换。

![界面](ui.png)

> 本项目不是 Tor Project、InviZible Pro 或 KernelSU 的官方项目。
> 它只是网络桥管理工具，不是 VPN；不保证匿名、可用性或特定用途。
>
> **仅限学习使用，请于24小时内删除。** 本项目用于学习、研究与技术交流；不得用于任何非法用途。详情见 [DISCLAIMER.md](DISCLAIMER.md)。


## 仓库结构

```
.
├── app/                 Android App（Gradle 根项目在仓库根目录）
├── module/              KernelSU / Magisk 模块（Tor AutoBridge v1.1）
├── dist/                构建好的安装包（App APK / 模块 zip）
├── ui.png               App 界面截图
├── CHANGELOG.md
└── LICENSE
```

- App：`dev.lcs.torautobridge`，Android 8.0+，versionName **1.8**
- 模块：id `tor_autobridge`，**v1.1**（修复开机时 `service.sh` 提前退出的问题）
- 目标 InviZible：包名 `pan.alexander.tordnscrypt.stable` 的当前目录结构

## 安装

### App

- 安装包：`dist/TorBridgeManager-v1.8.apk`（**debug 签名**，可直接安装；不适合发布到应用商店）
- 需要：Android 8.0+；使用 Moat、测速、导入需要有网络。
- root 是可选的：
  - 「导入 InviZible」「应用」「启用所选」「启用最快」「自动应用」「读生效桥」「重载 Tor」「Tor 日志」会执行 `su`；
  - 第一次使用这些功能时由 KernelSU / Magisk 弹授权；安装和打开 App 不会申请 root。

### 模块（可选）

- 安装包：`dist/tor-autobridge-v1.1.zip`
- 在 KernelSU / Magisk 管理器里安装并重启手机。
- 模块需要 root，日志在 `/data/adb/tor-autobridge/autobridge.log`。
- 详细用法与配置见 [module/README.md](module/README.md)。

> **不要同时开两个自动换桥**：App 的「Tor 不通时自动切最快」和模块的 heal 都会改 `tor.conf`。用模块时建议关掉 App 的自动应用；反过来只用 App 时可以不装模块。

## App 功能

- **拉取**：`拉取桥` 从 Tor Moat（`bridges.torproject.org/moat/circumvention/settings`）拉取 `obfs4` + `webtunnel`。
- **测速**：TCP connect 测速，**超时 4 秒**，失败显示 **`超时不可用`**；可按延迟、协议、国家排序。
- **多选**：每行复选框；全选 / 清除 / 删除所选；有选中时测速、导入、启用、复制、分享只作用于所选。
- **启用最快**：读取 InviZible 当前桥类型，选该类型里延迟最低的桥应用。
- **启用所选**：把勾选的**同一种类型**的桥同时写入 `tor.conf`，并重载 Tor。
- **导入 InviZible**：把非超时桥合并进 `bridges_custom.lst`（保留已有条目、去重）。
- **自动拉取**：分钟数（0 = 关闭，最小 5 分钟），开机后由 BootReceiver 恢复。
- **自动应用**：每个周期经 9050 检查 Tor 是否真能出网；不通则应用最快的桥（会轮换候选）。
- **读生效桥**：读取 `tor.conf`，给实际生效的桥打「生效」标记。
- **查国家**：按端点 IP 查国家，列表显示；排序可按「国家 → 延迟」。
- **复制 / 分享**：长按单条复制；选择栏复制/分享；点桥的对话框支持分享单条。
- **通知**：后台拉到新桥、自动切桥成功、所有桥测速超时时通知（Android 13+ 需通知权限）。
- **重载 Tor / Tor 日志**：发送 HUP；查看 `Tor.log` 末尾 200 行。
- **其他**：手动添加/删除桥、Tor 9050 状态、上次拉取时间、统计（可用/超时/未测）、排序方式与自动拉取间隔持久化。
- 界面为紧凑的 Tor 风格深色主题。

### App 的 root 操作与文件

所有改动都由用户点击按钮触发，使用 `su` 执行 APK 内置的脚本：

- 读写 `InviZible` 的 `shared_prefs/TorPlusDNSCryptPref.xml`（只读取类型）；
- 读取/改写 `app_data/tor/tor.conf`，改写前备份到 `/data/local/tmp/tor.conf.bridgepicker.bak`；
- 合并 `app_data/tor/bridges_custom.lst`；
- 发送 `SIGHUP` 重载 Tor；读取 `logs/Tor.log`。

路径查找顺序：`/data/user/0/pan.alexander.tordnscrypt.stable` → `/data/data/...` → `/proc/1/root/data/user/0/...`。这些操作需要 root；InviZible 的界面保存可能覆盖 `tor.conf`，这与工具无关。

## 重要限制

- **App 的测速网络路径**：如果 App 不在 InviZible 的「排除应用（clearnetApps）」里，App 自己的测速/查国家/拉取流量也会经过 Tor，测到的是“经 Tor 到桥”的延迟，不代表手机直连的可达性。要测真实直连：把「Tor 桥管理器」加入 InviZible 排除应用再测。
- **Moat 共享桥**：本工具只解析 Moat 返回的 obfs4 / webtunnel（Moat 对 cn 也可能返回 snowflake，但本工具不解析），桥随时可能失效；Moat 可能限流或返回空。
- **类型限制**：InviZible 一次只管理一种桥类型。在本 App 里混选 obfs4 + webtunnel 启用会被拒绝；InviZible 界面只显示当前类型，保存设置可能覆盖工具写入的 tor.conf。
- **测速不是协议握手**：只做 TCP 连接（4 秒）；不代表 obfs4/webtunnel 一定能握手成功。
- **InviZible 结构**：脚本按当前 InviZible Pro 的包名、prefs 名和 `app_data/tor/tor.conf` 结构工作；InviZible 大版本变化后可能需要更新。
- **自动应用是尽力而为**：只检查一次并应用，不等待验证；失败等下一个周期再试。模块的 heal 会更稳（带等待与恢复）。
- **WebTunnel 通常更慢**：受 TLS/HTTP + 反代/CDN + 桥线路影响；obfs4 往往更快，但取决于具体桥。
- **通知**：Android 13+ 需要 `POST_NOTIFICATIONS`；未授权时通知会被跳过。
- **查国家**：会把端点 IP 发给 ipinfo.io；不点「查国家」不会发送。接口失败/限流时国家留空。
- **隐私**：本工具不发送遥测；但它会访问 `bridges.torproject.org`，以及（可选）`ipinfo.io`。

历次变化见 [CHANGELOG.md](CHANGELOG.md)。

## 构建

App：

```sh
# 需要 JDK 17+、Android SDK（platform 34、build-tools）
export ANDROID_HOME="$HOME/android-sdk"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
./gradlew assembleDebug --console=plain
# 输出 app/build/outputs/apk/debug/app-debug.apk
```

- 仓库不包含 `local.properties`；用环境变量或自行创建 `local.properties`（`sdk.dir=...`）。
- 在 ARM64 Linux 上如果 `aapt2` 未正常执行，可在**用户级** `~/.gradle/gradle.properties` 里设置 `android.aapt2FromMavenOverride`，不要提交到仓库。
- 需要 Gradle Wrapper（已包含）；`./gradlew` 会下载 Gradle 8.9。
- 仓库根目录即 Android 项目；`module/` 是 KernelSU 模块，不参与 Gradle 构建。

模块：

```sh
cd module
zip -r9 ../dist/tor-autobridge-v1.1.zip module.prop service.sh autobridge.sh uninstall.sh config.sample.sh README.md
```

## 免责声明

完整内容见 [DISCLAIMER.md](DISCLAIMER.md)。本项目按“现状”提供，不作任何担保；仅限学习使用，请于24小时内删除。

## License

[MIT](LICENSE)
