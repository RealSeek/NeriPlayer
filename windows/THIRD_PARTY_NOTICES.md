# NeriPlayer Windows 第三方软件与许可证说明

NeriPlayer Windows 基于原 NeriPlayer 项目移植，并使用下列第三方软件。各组件仍受其各自许可证约束；本文件不是对这些许可证的替代。

## 原项目与品牌资源

- NeriPlayer 原项目：GNU General Public License v3.0
  - 项目：https://github.com/cwuom/NeriPlayer
  - 许可证：https://github.com/cwuom/NeriPlayer/blob/master/LICENSE
- `desktop/icon.svg` 与由其转换得到的 `desktop/icon.ico` 来自原项目 `icon/neriplayer.svg`。移植时仅将 SVG 画布单位由 `pt` 改为等尺寸的 `px`，图形路径与颜色未改变。

## 核心运行时组件

- NewPipe Extractor v0.26.0：GNU General Public License v3.0
  - 项目：https://github.com/TeamNewPipe/NewPipeExtractor
- vlcj 4.8.3：GNU General Public License v3.0
  - 项目：https://github.com/caprica/vlcj
- VLC media player / libVLC 3.0.21：由多个 GPL、LGPL 及兼容许可证组件构成
  - 项目：https://www.videolan.org/vlc/
  - Windows 安装包保留了 VLC 上游分发中的 `COPYING.txt`、`LICENSE.rtf`、`README.txt` 与 `THANKS.txt`，请以这些随包文件为准。
- Java Native Access（JNA）5.14.0：Apache License 2.0 或 LGPL-2.1-or-later
  - 项目：https://github.com/java-native-access/jna

## 应用框架、网络与工具库

- Kotlin、Kotlinx Coroutines、Kotlinx Serialization、Kotlinx DateTime：Apache License 2.0
- Compose Multiplatform、Jetpack Compose 相关组件与 Skiko：Apache License 2.0
- Ktor Client 3.0.1：Apache License 2.0
- OkHttp 4.12.0 与 Okio：Apache License 2.0
- ZXing Core 3.5.3：Apache License 2.0

上述组件会继续引入其各自的传递依赖，包括 NewPipe Extractor 使用的 HTML、JSON、Protocol Buffers 与 JavaScript 解析组件，以及 Compose/JVM 运行时依赖。它们分别受上游项目许可证约束。安装目录内随 Java 运行时提供的 `legal` 文件和 VLC 上游许可文件均应保留。

## 许可证正文

- 本项目的 GNU GPL v3.0 正文见仓库根目录与安装目录中的 `LICENSE`。
- Apache License 2.0：https://www.apache.org/licenses/LICENSE-2.0
- GNU GPL v3.0：https://www.gnu.org/licenses/gpl-3.0.html
- GNU LGPL v2.1：https://www.gnu.org/licenses/old-licenses/lgpl-2.1.html

