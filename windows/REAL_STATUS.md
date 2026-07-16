# NeriPlayer Windows 移植真实状态

更新时间：2026-07-16

本文只记录当前源码、自动测试、真实网络冒烟和发行产物能够证明的事实。实现完成不等于已经通过人工听音或界面验收；两者在下文分开记录。

## 当前结论

当前 Windows 版的核心功能、自动测试、绿色便携版和本机界面/本地播放验收均已完成。在线来源现已补齐网易云推荐/排行榜/用户歌单、Bilibili 收藏夹/合集、YouTube Music 推荐/资料库/歌单详情；网易云目录已通过真实网络冒烟，Bilibili 与 YouTube 的账号目录仍需使用有效登录会话复验。

## 已验证事实

### 编译与自动测试

- Java 21 通过 mise 调用；Gradle wrapper 版本为 8.11.1。
- 2026-07-16 已运行 `:shared:jvmTest :desktop:jvmTest :desktop:verifyWindowsDistribution`，结果为 `BUILD SUCCESSFUL`。
- `createDistributable`、`portableZip`、`verifyPortableDistribution` 与 `verifyWindowsDistribution` 已通过。受限环境中的 WiX ICE 无法访问 Windows Installer 服务；切换到获准访问该服务的构建环境后，标准 `packageExe` 与 `packageMsi` 均成功完成，并继续通过反编译载荷审计。
- 测试覆盖网易云推荐/排行榜/歌单详情，Bilibili 创建与收藏的收藏夹、合集展开与 UID 回退，YouTube Music 资料库/推荐/歌单详情 `browse` 解析，以及原有三平台搜索、取流、登录与 Cookie 路径；其余覆盖包括歌词、队列/歌单/历史/统计持久化、下载、路径恢复和同步冲突处理。
- YouTube Chrome 登录已运行 8 秒真实 CDP 冒烟，确认隔离 Chrome 启动、Google 登录页 target 跟踪、`Network.getCookies` 往返、导航瞬断重试、`Browser.close` 和临时资料清理链路正常。
- 一起听测试覆盖协议模型、轨道映射、邀请链接、房间号/昵称/UUID 约束、服务端时钟进度、漂移规划、客户端事件幂等字段、设置身份持久化、HTTP 控制重试、旧 `TRACK_FINISHED` 降级，以及身份恢复暂时失败后继续自动重连。
- 当前环境无权写入 Kotlin daemon 目录时，Gradle 会回退到进程内编译；最终构建成功是判定依据。

### 在线来源

| 来源 | 实现状态 | 当前验证 |
| --- | --- | --- |
| 网易云音乐 | Cookie/二维码登录、推荐歌单、官方排行榜、用户歌单与详情、搜索、取流、歌词、播放/收藏/下载 | 推荐 10、榜单 62、首榜详情 99 首的真实匿名目录冒烟通过；自动测试通过 |
| Bilibili | 扫码/Cookie 登录、创建/收藏的收藏夹、视频合集展开、匿名/WBI 搜索、分 P、DASH/Dolby/FLAC、durl 回退 | 目录与合集契约测试通过；当前本机旧会话返回 `-101`，需重新扫码后做账号目录复验 |
| YouTube | Chrome 登录、结构化 AuthBundle、首页推荐、资料库与歌单详情、Innertube `WEB_REMIX` 搜索/player、NewPipe 回退 | `browse`/搜索/player 自动测试通过；本机持久化会话已失效，需重新登录后做账号目录和播放复验 |

### 数据与安全

- 本地库、队列、歌单、历史、统计、下载任务和同步快照使用 `%APPDATA%\NeriPlayer`。
- 网易云、Bilibili、YouTube 与同步凭据使用 Windows DPAPI 保存。
- 临时流地址会在媒体库、队列、歌单、历史、下载任务、同步快照和远端同步编码前剥离。
- 三个平台均可在重启后使用稳定 ID 重新解析播放地址。
- 网易云无可用播放地址时支持按歌名/歌手自动匹配 Bilibili 换源；播放错误会刷新一次临时地址，仍失败时自动跳过。
- 下载任务恢复会拒绝目标目录外路径；取消和快速重试使用独立尝试编号隔离旧协程。
- 网络日志与异常不回显完整签名 URL、Cookie 或远端响应正文。

### 播放、界面与 Windows 集成

- Compose Desktop 主窗口、导航、媒体库、在线来源、完整播放页、歌词、下载、统计、音频和应用设置页面均已接线；三个在线来源均提供目录/资料库、搜索和歌单详情二级页面，详情支持整单播放、收藏、加入本地歌单和下载。
- 本地库支持目录递归扫描和 sidecar 原文/翻译/音译歌词及封面；队列支持上移、下移、移除、清空与播放模式切换。
- libVLC 播放器、队列、进度、音量、倍速、10 段均衡器和 WASAPI 独占模式均已接入。
- 系统托盘、关闭到托盘、动态窗口标题/托盘提示、全局媒体键、系统通知和双击音频启动均已接入。
- Windows 系统媒体能力采用全局媒体键、托盘控制和系统通知实现；当前不是 WinRT SMTC 元数据会话。
- 本机从界面导入测试 MP3 和 WAV 后均已实际进入播放，确认窗口标题、进度条、暂停/继续、音量控件与进度停止；Bilibili 匿名搜索结果也已实际播放。
- 宽窗口、约 766 像素窄窗口、网易云/Bilibili/YouTube 来源页、网易云扫码对话框、音频设置页和关闭到托盘均已在最终 EXE 上目视验收。2026-07-16 14:50 再次启动本次便携版应用镜像，确认原版窗口图标、完整播放页和可编辑队列正常显示且无布局重叠。

### 一起听

- 已接入独立页面、完整播放页入口和设置页，提供创建/加入、成员与队列、房间设置、邀请复制/粘贴、服务测试、刷新、断开、重连和离开操作。
- HTTP 与 WebSocket 协议对齐 `NeriPlayer-LTW` 固定提交 `ea293850bde629ac56c8369140bf3b67c078d2f4`，包含房间版本门控、HMAC 房间令牌、服务端时钟偏移估算、自动重连和成员身份恢复。
- 桌面播放器的播放、暂停、跳转、切歌、队列、循环/随机与曲目结束都经过房主/听众控制策略；应用远端状态时会抑制本地事件回发。
- 听众在房间开启直链共享时会请求房主权威直链；房主收到 `link_requested` 后发布 `LINK_READY`，关闭共享时不下发临时地址。
- 2026-07-16 使用 Windows 客户端实现连接默认服务完成三次真实冒烟。最新一次房间 `HAMVL9` 有 2 名成员，依次验证创建、双方 WebSocket、`REQUEST_LINK`/`LINK_READY` 和听众 `REQUEST_PAUSE`，最终房间版本为 5。
- `createDistributable` 与 `verifyWindowsDistribution` 已通过，发行门禁确认包内包含一起听会话运行时与桌面播放器同步控制器。
- 已在最终 EXE 中目视验收一起听未入房页：1186 像素宽窗口使用双栏，724 像素窄窗口切换为纵向布局，输入框、操作按钮和底部播放器均无重叠。活动房间页的协议与控制通过真实双客户端冒烟验证，尚未逐项执行人工长曲目播放。

### Windows 发行

- 构建生成 Windows x64 EXE/MSI 安装包与绿色便携 ZIP，不生成 DMG 或 DEB。
- VLC 3.0.21 Windows x64 使用固定 SHA-256 下载并随应用资源打包。
- MSI 注册 MP3、FLAC、WAV、M4A、AAC、OGG、Opus 文件关联。
- 已加入原项目正式图标的多尺寸 `desktop/icon.ico`；窗口与托盘也使用和原版 `icon/neriplayer.svg` 路径数据一致的 `desktop/icon.svg`。
- 已加入项目 GPL-3.0 `LICENSE` 与 `THIRD_PARTY_NOTICES.md`，构建会将它们复制到安装资源。
- 已增加 `verifyWindowsDistribution` 与 `verifyPortableDistribution`，用于检查 NeriPlayer.exe、libVLC、NewPipe Extractor、YouTube Innertube 搜索/代理运行时、原版运行时图标、许可证和便携 ZIP 结构。
- 最终 MSI：`desktop/build/compose/binaries/main/msi/NeriPlayer-1.0.0.msi`。大小 188,607,103 字节，SHA-256 为 `FFE37FC2E556856EEB6BC99E614FE691EDFC600BFBD2595436F769E20B071061`。
- 最终 EXE 安装器：`desktop/build/compose/binaries/main/exe/NeriPlayer-1.0.0.exe`。大小 189,242,368 字节，SHA-256 为 `BBBF579390E4FFAF559150958B5AA73254106B3135FBA31EABE0B7DC729FB1BB`。
- 绿色便携版：`desktop/build/compose/binaries/main/portable/NeriPlayer-1.0.0-portable.zip`。大小 187,479,262 字节，SHA-256 为 `713D763E8CCEABAE5C4A4AB68F6990AA73BA7EB2780047295A7E1D711335B956`。
- MSI 已使用 WiX `dark.exe` 反编译并提取载荷，确认包含 `YouTubeMusicSearchClient`、`YouTubeProxySelector`、结构化 `YouTubeAuthBundle`/`YouTubeAuthCookie`、持久 `CdpPageSession`、Bilibili 扫码、LRCLIB、NewPipe Extractor、`libvlc.dll`、项目 `LICENSE`、`THIRD_PARTY_NOTICES.md`、一起听会话与桌面控制器类、原项目图标和 MP3/FLAC/WAV/M4A/AAC/OGG/Opus 关联。
- EXE 安装器已提取内嵌 MSI 并反编译载荷，独立确认其中包含 `YouTubeMusicSearchClient` 与 `YouTubeProxySelector`；EXE 与独立 MSI 由 jpackage 分别生成，不以安装数据库哈希相同作为完成条件。

## 外部环境复验

本轮本机验收已覆盖最终 EXE 启动、本地 MP3 播放、宽/窄窗口、完整播放页、可编辑队列、来源页、扫码对话框、音频设置和关闭到托盘。剩余是用户环境才能确认的事项：

1. 重新扫码 Bilibili，并实测创建/收藏的收藏夹、视频合集和账号权限歌曲播放（当前旧会话返回 `-101`；匿名播放已通过）。
2. 在 Chrome 中重新完成 Google 登录，并实测 YouTube Music 首页推荐、资料库、歌单详情和播放（当前保存会话已失效）。
3. 在不同用户机上实际安装 EXE 或 MSI，验证开始菜单图标和文件双击关联。

## 已知限制

- 当前机器的 Java 网络栈不会自动继承 Chrome 的代理扩展路径；YouTube 客户端现按环境/JVM代理、系统代理、常见本地 Mihomo 混合端口的顺序选择路由，真实搜索已通过。匿名 `player` 对本次首条结果返回“视频无法播放”，登录态播放仍需在用户会话中复验。
- 一起听默认服务是真实网络依赖；自建服务需与当前协议版本兼容，公开房间的状态只读接口由服务部署者决定是否增加访问控制。
- WASAPI 独占模式更改后需要重启播放器。
- libVLC 当前接口不可靠支持独立音调与连续声道平衡，因此没有提供会误导用户的控件。
- `DesktopPlayerManager.release()` 后在同一进程重新初始化的生命周期尚未设计为热重启；正常应用仅在退出时释放，不影响当前使用流程。
- 发行目标是 Windows x64，不承诺 Windows ARM64 或 32 位支持。
- 当前 EXE/MSI 未使用商业代码签名证书签名，Windows SmartScreen 可能显示“未知发布者”。
- 本机一起听未入房页已验收到 724 像素宽；其他页面此前验收到约 766 像素，更低分辨率需在目标机器上单独复验。

## 完成判定

不使用主观完成百分比。本次已有“全量测试、最新 MSI、包内审计、本地实际播放、人工 UI/系统集成验收”五项证据；在线服务与用户机器安装是外部复验项，不影响可交付 MSI 的完整性。
