# 一起听

NeriPlayer Windows 的一起听客户端兼容原项目当前的 `NeriPlayer-LTW` 协议。服务端只维护房间、成员、队列和播放状态，不代理媒体文件，也不接收网易云、Bilibili 或 YouTube 登录凭据。

## 使用

1. 先播放一首在线歌曲并建立队列。
2. 从侧栏或完整播放页进入“一起听”。
3. 确认昵称和服务器地址，点击“创建并连接”；也可输入 6 位房间号加入。
4. 房主可复制 `neriplayer://listen-together/join` 邀请。对方可直接打开该链接，或在页面中从剪贴板读取。

房间设置包含：

- 允许听众控制播放；
- 成员进出房间时自动暂停；
- 共享房主解析的音频直链。

共享直链可能带有第三方平台的短期签名，只应在可信房间开启。直链只存在于运行时房间状态，不会写入本地曲库、队列持久化或跨设备同步文件。

## 自建服务

服务端源码与 Cloudflare 部署说明：

- [TheSmallHanCat/NeriPlayer-LTW](https://github.com/TheSmallHanCat/NeriPlayer-LTW)
- 客户端当前对齐提交：`ea293850bde629ac56c8369140bf3b67c078d2f4`

部署后，在“一起听”页面或“设置 -> 一起听”中填写完整的 `https://` Worker 地址并点击“测试”。自建实例必须配置 `LISTEN_TOGETHER_TOKEN_SECRET`，并绑定服务端仓库定义的 Durable Object。

客户端使用以下接口：

| 接口 | 用途 |
| --- | --- |
| `POST /api/rooms` | 创建房间 |
| `POST /api/rooms/:roomId/join` | 加入房间 |
| `GET /api/rooms/:roomId/state` | 获取权威快照 |
| `POST /api/rooms/:roomId/control` | WebSocket 不可用时提交控制事件 |
| `GET /api/rooms/:roomId/ws?token=...` | WebSocket 实时同步 |
| `GET /healthz` | 服务可用性检查 |

## 同步规则

- 房间状态携带单调递增版本；客户端拒绝旧版本，连接静默时主动读取 HTTP 快照修复。
- 播放进度由服务端时间基准推导。小幅漂移使用 `0.98x`/`1.02x` 临时倍率收敛，大幅漂移直接跳转。
- 房主控制直接提交；听众控制使用 `REQUEST_*` 事件，由服务端按房间策略仲裁。
- 共享直链开启且听众缺少当前地址时，听众发送 `REQUEST_LINK`，房主使用 `LINK_READY` 回传权威地址。
- 播放结束使用 `TRACK_FINISHED`，由服务端协调成员并提交下一首状态。
- 房主心跳超时后房间进入离线宽限；客户端保留房间身份并指数退避重连，必要时重新加入恢复令牌。
- WebSocket 长时间无消息时客户端会刷新权威状态并主动重连；HTTP 控制回退最多重试三次。
- 旧服务端返回不支持 `TRACK_FINISHED` 时，客户端自动降级发送等价 `SET_TRACK`。

## 验证

```powershell
$wrapper = ".\gradle\wrapper\gradle-wrapper.jar"

mise exec java@21 -- java -classpath $wrapper org.gradle.wrapper.GradleWrapperMain :shared:jvmTest :desktop:jvmTest
mise exec java@21 -- java -classpath $wrapper org.gradle.wrapper.GradleWrapperMain :shared:runListenTogetherSmoke
mise exec java@21 -- java -classpath $wrapper org.gradle.wrapper.GradleWrapperMain :desktop:verifyWindowsDistribution
```

Windows MSI 的标准 `packageMsi` 任务需要可用的 WiX 3.x 和 Windows Installer 服务。受限构建环境若无法运行 WiX ICE，可保留 jpackage 临时工程并用 `light.exe -sval` 生成产物；交付前仍需用 `dark.exe` 反编译 MSI，核对应用载荷与文件关联。

真实冒烟会在默认服务创建一个短期测试房间，验证双方 WebSocket、共享直链请求/回传和听众控制；房主断开后房间由服务端自动清理。
