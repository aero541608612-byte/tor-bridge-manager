# Changelog

## App v1.8 (2026-12-20)

- 文档：加入完整的 `DISCLAIMER.md`、README 免责声明、模块 README 提示；裁剪截图中的状态栏运营商信息；

- 仓库整理：App 与 KernelSU 模块合并到同一仓库（`module/`），准备 GitHub 发布；
- 新增 App 启动图标（自适应图标）；
- 清理机器相关的 Gradle 配置，加入 Gradle Wrapper；
- 文档重写；加入 LICENSE、.gitignore、CHANGELOG；
- 国家查询 User-Agent 通用化；
- 构建产物放到 `dist/`。

## App v1.7

- 修复筛选 Spinner 在深色主题下不显示当前选项的问题（自定义 Spinner 视图）。

## App v1.6

- 搜索/筛选（IP/域名/国家；全部/可用/超时/未测/obfs4/webtunnel）；
- 「读生效桥」：读取 tor.conf 并给生效桥打标记；
- 「查国家」：ipinfo.io 查询并显示国家；
- 排序新增「国家 → 延迟」；
- 复选后「复制」「分享」；对话框单条分享；
- 通知：后台新桥 / 自动切桥 / 全部超时；
- 「重载 Tor」按钮；「Tor 日志」查看窗口。

## App v1.5

- 长按列表项复制桥行。

## App v1.4

- 界面改为紧凑的 Tor 风格深色主题。

## App v1.3

- 多选（全选/清除/删除所选）；
- 启用所选（同类型多条桥）；
- 启用最快（读取 InviZible 当前类型）；
- 自动应用（Tor 不通时换最快桥，周期与自动拉取一致）。

## App v1.2

- 界面美化：卡片、协议 chip、延迟徽章；
- 手动添加/删除桥；
- Tor 状态、上次拉取时间、统计；
- 拉取后自动给新增桥测速；
- 前台自动刷新。

## App v1.1

- 一键导入 `bridges_custom.lst`（合并去重）；
- 应用桥时自动追加自定义列表；
- 拉取/应用后刷新前台列表。

## App v1.0

- 初始版本：Moat 拉取（obfs4/webtunnel）、4 秒 TCP 测速、排序、自动拉取、应用到 InviZible、`su` 脚本。

## Module v1.1 (2026-12-20)

- 修复 `service.sh` 在开机时因 `/data/user/0` 尚不可见而直接退出的问题；
- `autobridge.sh` 使用 `/proc/1/root` 回退路径；
- module 版本号提升到 1.1。

## Module v1.0

- 初始版本：KernelSU/Magisk daemon，Moat 拉取、同步自定义列表、Tor 不通时尝试候选桥并 SIGHUP。
