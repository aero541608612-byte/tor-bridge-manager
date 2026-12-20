# Tor AutoBridge (KernelSU / Magisk 模块)

> **仅限学习使用，请于24小时内删除。** 本项目用于学习、研究与技术交流；不作任何担保。完整免责声明见同目录 `DISCLAIMER.md`。

当前版本：v1.1（修复开机启动时 `/data/user/0` 尚不可见导致 service.sh 提前退出的问题；启动后 daemon 使用 `/proc/1/root` 回退路径）。

给 InviZible Pro 自动拉 Tor 桥的程序：

- 定时从 **Tor Moat**（`bridges.torproject.org/moat/circumvention/settings`）拉取 `obfs4` 和 `webtunnel` 桥；
- 把新桥合并进 InviZible 的 `bridges_custom.lst`（保留你已有的桥和其他类型的桥）；
- **Tor 进程在、但 SOCKS 不通**时，按顺序拿候选桥写 `tor.conf` 并 `kill -HUP` 重载 Tor，验证通了就停下；都不行就恢复原配置；
- 仅当 InviZible 处于**自定义桥**模式（`useOwnBridges=true`），且当前桥类型是 `obfs4` / `webtunnel` 时工作（换类型后自动跟随；其他类型不处理）。

## 安装

1. 把 `tor-autobridge-v1.1.zip` 放到手机（例如 `/sdcard/Download/`）。
2. 打开 **KernelSU 管理器 → 模块 → 安装**，选择该 zip。
3. 重启手机。
4. 等 1–2 分钟，看日志：

```sh
su -c 'tail -n 50 /data/adb/tor-autobridge/autobridge.log'
```

手动命令（root）：

```sh
su -c 'sh /data/adb/modules/tor_autobridge/autobridge.sh status'
su -c 'sh /data/adb/modules/tor_autobridge/autobridge.sh fetch'
su -c 'sh /data/adb/modules/tor_autobridge/autobridge.sh heal'
su -c 'sh /data/adb/modules/tor_autobridge/autobridge.sh stop'
su -c 'sh /data/adb/modules/tor_autobridge/autobridge.sh apply obfs4 "<bridge string>"'
```

模块目录名可能是 `tor_autobridge`（id 去掉了连字符）。如果没有，找 `/data/adb/modules/` 下对应目录。

> 也可以不安装模块，直接把 `autobridge.sh` 拷到 `/data/local/tmp/` 手动执行：
> `su -c 'sh /data/local/tmp/autobridge.sh fetch'`（不带守护进程）。

## 工作方式

- 守护进程每 `CHECK_INTERVAL` 秒醒来一次：
  - `last_fetch` 超过 `REFRESH_HOURS` → 调 Moat 拉一次（**Tor 通的时候会经 Tor 拉**；VPN 没开时直连）；成功后同步自定义桥列表。
  - 若 Tor 进程在但 `https://example.com` 经 9050 不通 → 进入 heal：把 `tor.conf` 的 `UseBridges/Bridge/ClientTransportPlugin` 换成候选桥，`SIGHUP`，等 `BOOTSTRAP_TIMEOUT` 秒，用 SOCKS 访问 `https://example.com`；成功就保留，失败试下一个（最多 `MAX_TRY` 条），全失败恢复原 tor.conf。
- 只有 **Tor 在跑但不通** 才 heal；Tor 正常时只拉桥，不动 tor.conf。
- 原 `tor.conf` 备份在 `/data/adb/tor-autobridge/tor.conf.bak`，候选桥在 `/data/adb/tor-autobridge/candidates/`。

## 配置

`/data/adb/tor-autobridge/config.sh`（首次启动从 `config.sample.sh` 复制）：

- `REFRESH_HOURS`（默认 12）
- `CHECK_INTERVAL`（默认 600 秒）
- `BOOTSTRAP_TIMEOUT`（默认 120 秒）
- `HEAL_COOLDOWN`（默认 1800 秒，避免反复折腾）
- `MAX_CANDIDATES`（默认 20，每种类型最多保留）
- `MAX_TRY`（默认 4，每次 heal 最多试几条）
- `MOAT_COUNTRY`（默认 `cn`）

改完 `config.sh` 要重启守护进程（`autobridge.sh stop` 后重启手机/模块，或手动再跑 daemon）。

## 注意 / 已知限制

- **没有做“桥的 TCP 可达性”预筛选**：InviZible VPN 在运行时，普通 shell 的流量也会被路由进 Tor/VPN，测不了真实直连；所以改用在 Tor 真正不通时逐条“换上→重载→看是否通”的方式验证。每换一条可能要等几十秒到 2 分钟。
- 只在当前桥类型是 **obfs4 或 webtunnel** 时工作（InviZible 一次只能启用一种桥类型）。你切到 snowflake/conjure 等，它不会自动改类型，也不会 heal；使用默认桥/不使用桥时也不会操作。
- 会直接改 InviZible 的 `app_data/tor/tor.conf`、`bridges_custom.lst` 并给 Tor 发 `HUP`；如果你随后在 InviZible 界面里**保存**桥设置，它可能把配置覆写回界面的选择。
- 刷新候选时优先在 Tor 正常的时候做（此时能连 Moat）；如果 Tor 已死且 VPN 是“全走 Tor”，可能连 Moat 都出不去，只能靠之前缓存的候选。
- Moat 返回的桥同样是**共享桥**，有的很快失效；本工具只是省去手动申请/复制，不保证每条都能用。
- 模块需要 root；daemon 是一个 root 后台 shell 循环（每 10 分钟一次，开销很小）。
- 需要 InviZible 版本仍是当前结构（包名 `pan.alexander.tordnscrypt.stable`，pref `ownBridgesObfs`，`app_data/tor/tor.conf`）。
- 自动更新/换类型未实现；`ownBridgesObfs` 不动，所以 InviZible 界面显示的桥类型不变。

## 卸载

在 KernelSU 管理器里卸载模块（或删除 `/data/adb/modules/tor_autobridge`），再删 `/data/adb/tor-autobridge` 即可（删除前建议把 `bridges_custom.lst` 留一份）。

## 目录

```
tor-autobridge/
  module.prop
  service.sh
  autobridge.sh
  uninstall.sh
  config.sample.sh
  README.md
  DISCLAIMER.md
```
打包命令（在 `module/` 目录运行）：

```sh
zip -r9 ../dist/tor-autobridge-v1.1.zip module.prop service.sh autobridge.sh uninstall.sh config.sample.sh README.md DISCLAIMER.md
```
