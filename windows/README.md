# NeriPlayer Windows

NeriPlayer 的 Windows x64 移植版，使用 Kotlin Multiplatform、Compose Multiplatform Desktop 与 libVLC 构建。应用面向 Windows 10/11，提供本地音乐与网易云音乐、Bilibili、YouTube 多来源播放，并将 VLC 与 Java 运行时一并打入 EXE/MSI 安装包和绿色便携版，用户无需另装播放器运行库。

## 当前状态

核心功能已完成首版实现，shared 与 desktop 自动测试均已通过，最新 Windows EXE/MSI 安装包和绿色便携版均已生成并完成包内审计。本机已验证最终应用启动、本地 MP3 播放、宽/窄窗口和托盘行为；在线来源的真实播放仍取决于用户自己导入的凭据与外网可达性。详细证据见 [REAL_STATUS.md](REAL_STATUS.md)。

| 能力 | 状态 | 说明 |
| --- | --- | --- |
| 本地音乐 | 已实现 | 单文件/文件夹递归导入，MP3、FLAC、WAV、M4A、AAC、OGG、Opus，sidecar 歌词/封面，持久化媒体库与队列 |
| 播放器 | 已实现 | 播放/暂停、进度、音量、上一首/下一首、队列编辑、顺序/单曲循环/随机播放、失败刷新与自动跳过 |
| 完整播放页 | 已实现 | 封面、完整控制、收藏/下载/队列、LRC/YRC 逐字歌词、翻译、音译、偏移、编辑与复制 |
| 网易云音乐 | 已实现 | Cookie/扫码登录、推荐歌单、官方排行榜、用户歌单与详情、搜索、播放、歌词、收藏、下载、Bilibili 自动换源 |
| Bilibili | 已实现 | 扫码/Cookie 登录、创建与收藏的收藏夹、视频合集与详情、WBI 搜索、分 P、DASH/Dolby/FLAC 与 durl 回退 |
| YouTube | 已实现 | Chrome 网页登录、首页推荐、YouTube Music 资料库与歌单详情、Innertube 搜索/播放、临时地址自动刷新 |
| 歌单与收藏 | 已实现 | 系统收藏、自建歌单创建/重命名/删除、跨来源加歌与移歌 |
| 下载管理 | 已实现 | 进度、取消、重试、删除文件、临时文件隔离与恢复校验 |
| 历史与统计 | 已实现 | 播放历史、播放次数、累计时长、日期统计 |
| 音频设置 | 已实现 | 倍速、10 段均衡器、预设、WASAPI 独占模式 |
| 跨设备同步 | 已实现 | GitHub/WebDAV、v2 文档、删除墓碑、历史去重、统计设备分片、冲突重试 |
| 一起听 | 已实现 | 创建/加入房间、WebSocket 实时同步、房主/听众权限、队列与模式、共享直链、邀请深链、自定义服务端与离线恢复 |
| Windows 集成 | 已实现 | 系统托盘、关闭到托盘、全局媒体键、系统通知、文件关联 |
| Windows 发行 | 已配置 | Windows x64 EXE/MSI 安装包与绿色便携 ZIP，捆绑 VLC、Java 运行时、原版应用图标与许可证 |

## 主要能力

### 本地媒体与播放

- 本地媒体库、播放队列、歌单、历史、统计和下载任务保存在 `%APPDATA%\NeriPlayer`。
- 可递归扫描音乐文件夹，并识别同名 `.lrc`/`.yrc`、翻译/音译歌词和同名/`cover`/`folder` 封面。
- libVLC 3.0.21 Windows x64 由构建脚本下载、固定 SHA-256 校验并随 MSI 分发。
- 播放统计只在播放器真正进入可播放且正在播放的状态后累计，暂停和跳转不会被误算为收听时长。
- 远端歌曲使用稳定平台 ID 保存。网易云、Bilibili、YouTube 的临时签名流地址不会写入持久化文件或同步文档，重启后会重新解析。

### 在线来源

- 网易云音乐支持用户粘贴登录 Cookie 和二维码登录；在线页可浏览匿名推荐歌单、官方排行榜、登录用户歌单及完整歌曲详情。
- Bilibili 支持官方二维码扫码登录、手工 Cookie 导入和匿名搜索；登录后可浏览本人创建/收藏的收藏夹与视频合集，并展开合集内容。
- YouTube 使用本机 Google Chrome 的隔离临时资料完成 Google 登录；登录后可浏览 YouTube Music 首页推荐、资料库歌单和歌单详情。登录器采集作用域 Cookie、真实请求头、账号索引、Origin、UA 与 `ytcfg` 会话状态，并作为结构化 AuthBundle 加密保存。
- 三个平台的搜索与远端歌单歌曲都可播放、整单加入队列、收藏、加入自建歌单或下载；临时地址按稳定平台 ID 延迟解析和自动刷新。
- 网易云没有返回可播放地址时会按歌名与歌手自动匹配 Bilibili 音源；远端播放失败会先刷新一次地址，再按队列策略跳过。

### 歌词、下载与音效

- 支持 LRC、YRC、逐字时间轴、翻译和音译歌词匹配；网易云优先使用 YRC，三来源缺词时可从 LRCLIB 补全同步歌词。
- 完整播放页可调整歌曲级歌词偏移，编辑原文/翻译/音译并复制歌词；修改会同步回当前队列、本地库与歌单。
- 下载任务采用独立 `.part` 文件，支持进度、取消、失败重试和删除；恢复任务会拒绝下载目录之外的目标路径。
- 支持播放速度、10 段均衡器和预设。WASAPI 独占模式需要重启应用后生效。
- 当前 libVLC 接口无法可靠提供独立音调和连续声道平衡，因此界面没有展示无效控制项。

### Windows 系统能力

- 关闭主窗口时隐藏到系统托盘；托盘菜单提供显示、播放/暂停、上一首、下一首和退出。
- 使用 Windows 全局媒体键处理播放控制，并通过系统托盘通知报告切歌、下载和错误。
- 当前采用“全局媒体键 + 动态托盘控制 + 系统通知”作为可验证的系统媒体集成方案，没有伪装成 WinRT SMTC 元数据会话。
- MSI 注册 MP3、FLAC、WAV、M4A、AAC、OGG、Opus 文件关联，并支持双击音频文件启动。

### 一起听

- 可从侧栏或完整播放页进入“一起听”，创建房间或输入 6 位房间号加入。
- 房间通过 WebSocket 同步当前歌曲、队列、进度、播放/暂停、跳转、列表循环、单曲循环和随机模式。
- 支持房主/听众角色、听众控制开关、成员进出自动暂停、房主离线宽限与自动重连。
- WebSocket 静默 watchdog 会主动重连，HTTP 控制回退最多重试三次；旧服务端拒绝 `TRACK_FINISHED` 时自动降级为 `SET_TRACK`。
- 可选共享房主已解析的临时音频直链；关闭后服务端会清除房间中的直链，听众改为本地解析。
- 支持复制和粘贴 `neriplayer://listen-together/join` 邀请，Windows 发行版启动后会为当前用户注册该链接协议。
- 默认使用 NeriPlayer 一起听服务，也可在页面或设置中填写自建 Cloudflare Worker 地址并测试可用性。部署与协议边界见 [docs/listen-together.md](docs/listen-together.md)。

## 登录与数据安全

- 不在源码、构建产物或日志中保存任何用户 Cookie。
- 网易云、Bilibili、YouTube 与同步凭据均通过 Windows DPAPI 保存；Bilibili 扫码及 YouTube Chrome 登录得到的 Cookie 也走同一加密存储，Chrome 临时登录资料会在完成或取消后清理。
- 日志和网络错误不会回显 Cookie、完整签名 URL 或远端响应正文。
- GitHub/WebDAV 同步文档、媒体库、队列、历史、歌单和下载任务在写入前都会剥离临时流地址。

## 构建

### 前置要求

- Windows 10/11 x64
- [mise](https://mise.jdx.dev/) 管理的 Java 21
- 首次构建可访问 VLC 下载镜像、Maven Central 与 JitPack
- 无需预装 VLC；构建会自动下载并校验固定版本

### PowerShell 7 命令

```powershell
$wrapper = ".\gradle\wrapper\gradle-wrapper.jar"

# 运行全部自动测试
mise exec java@21 -- java -classpath $wrapper org.gradle.wrapper.GradleWrapperMain :shared:jvmTest :desktop:jvmTest

# 启动开发版
mise exec java@21 -- java -classpath $wrapper org.gradle.wrapper.GradleWrapperMain :desktop:run

# 生成 Windows MSI，并自动校验 VLC、NewPipe 与许可证
mise exec java@21 -- java -classpath $wrapper org.gradle.wrapper.GradleWrapperMain :desktop:packageMsi

# 生成 Windows EXE 安装器
mise exec java@21 -- java -classpath $wrapper org.gradle.wrapper.GradleWrapperMain :desktop:packageExe

# 生成绿色便携 ZIP
mise exec java@21 -- java -classpath $wrapper org.gradle.wrapper.GradleWrapperMain :desktop:portableZip

# 单独校验 Windows 应用镜像
mise exec java@21 -- java -classpath $wrapper org.gradle.wrapper.GradleWrapperMain :desktop:verifyWindowsDistribution

# 对默认服务运行真实创建/加入、WebSocket、共享直链和听众控制冒烟
mise exec java@21 -- java -classpath $wrapper org.gradle.wrapper.GradleWrapperMain :shared:runListenTogetherSmoke
```

MSI 输出目录：

```text
desktop/build/compose/binaries/main/msi/
```

EXE 安装器输出：

```text
desktop/build/compose/binaries/main/exe/NeriPlayer-1.0.0.exe
```

绿色便携版输出：

```text
desktop/build/compose/binaries/main/portable/NeriPlayer-1.0.0-portable.zip
```

## 验证边界与已知限制

- Bilibili 匿名真实“搜索 + 音频 URL”及官方二维码创建/首次轮询冒烟已通过；网易云认证与二维码流程也已做真实接口验证。
- 网易云推荐、官方排行榜和榜单详情已通过真实匿名目录冒烟，当前响应为 10 个推荐、62 个榜单，首榜详情 99 首；三平台远端歌单结构、分页和详情解析均有自动测试。
- YouTube Chrome 登录的动态页面 target、作用域 Cookie、请求头、页面会话、AuthBundle DPAPI 往返、旧 Cookie 载荷迁移和动态鉴权头已有自动测试；隔离 Chrome 的 CDP 建连、重连和清理冒烟也已通过。实际 Google 账号登录与播放仍需用户在可访问 YouTube 的网络中复验。
- 本机已实际播放测试 MP3 和 WAV，并通过 Bilibili 匿名搜索与音频播放；一起听未入房页也已在宽窗口和 724 像素窄窗口中验收，双栏会正确切换为纵向布局，未发现控件重叠。
- 实际安装 EXE/MSI 后的文件关联操作尚需在用户机器上复验；MSI 安装数据库已确认 MP3、FLAC、WAV、M4A、AAC、OGG、Opus 七种关联记录。
- Windows 发行目标目前为 x64 EXE/MSI 与绿色便携 ZIP；项目没有生成 DMG、DEB 或 Android 安装包。
- 当前产物未使用商业代码签名证书签名，Windows SmartScreen 可能显示“未知发布者”。

## 新增功能接入清单

以下是后续新增来源、页面或播放能力时重复使用的通用模板，不表示当前功能仍未完成。每次改动至少完成这些检查，避免“代码存在但运行时未接线”：

- [ ] 数据模型使用稳定 ID，临时签名 URL 不进入持久化或同步。
- [ ] 功能已接入导航、播放队列、历史、歌单、收藏和下载所需入口。
- [ ] 过期远端 URL 有按稳定 ID 重新解析的路径。
- [ ] Cookie/令牌使用 DPAPI 或等价安全存储，日志和异常不回显敏感正文。
- [ ] 新依赖进入桌面运行时和 MSI，并补充 `THIRD_PARTY_NOTICES.md`。
- [ ] 播放控制已评估一起听房主/听众权限，远端状态应用不会再次回发为本地控制。
- [ ] 新格式补充启动参数识别、文件选择和 MSI 文件关联。
- [ ] 添加正常、失败、取消、重试和重启恢复测试。
- [ ] 运行 shared/desktop 全量测试、Windows 分发校验和实际播放/UI 验收。

## 项目结构

```text
NeriPlayer-Windows/
├── shared/     # 数据模型、在线 API、歌词、同步及 JVM 网络实现
├── desktop/    # Compose Desktop UI、libVLC 播放、持久化、下载与 Windows 集成
├── LICENSE
├── THIRD_PARTY_NOTICES.md
└── REAL_STATUS.md
```

## 许可证

本项目继承原 [NeriPlayer](https://github.com/cwuom/NeriPlayer) 的 GNU General Public License v3.0。完整正文见 [LICENSE](LICENSE)，第三方组件说明见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
