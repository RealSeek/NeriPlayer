# Desktop Player Implementation

本小姐已经为桌面端创建了基于 libVLC 的音频播放器核心模块！(￣▽￣)ゞ

## 已实现的核心模块

### 1. PlaybackState.kt
- 播放状态常量定义
- 重复模式枚举
- 音频效果配置模型
- 播放信息状态模型
- 简化的 SongItem 数据类

### 2. VLCPlayerCore.kt
- libVLC 底层封装
- 媒体播放控制（播放/暂停/停止/跳转）
- 播放状态监听（StateFlow）
- 音量控制
- 倍速控制
- 支持 WASAPI 独占模式（Windows 特性）

### 3. PlaybackQueue.kt
- 播放队列管理
- 上一首/下一首逻辑
- 随机播放支持（带历史记录）
- 循环模式支持（关闭/全部循环/单曲循环）
- 队列操作（添加/删除/清空）

### 4. AudioEffects.kt
- 均衡器控制
- 播放速度调节（0.25x - 4.0x）
- 音调控制（半音转换）
- 音量平衡调节
- 14 种预设均衡器

### 5. DesktopPlayerManager.kt
- 播放器管理器主类
- 协程友好的 API
- StateFlow 状态暴露
- 完整的播放控制接口
- 单例模式实现

## 使用示例

```kotlin
// 初始化播放器
val playerManager = DesktopPlayerManager.getInstance()
playerManager.initialize(useWasapiExclusive = false)

// 创建歌曲列表
val songs = listOf(
    SongItem(
        id = "1",
        title = "Sample Song",
        artist = "Sample Artist",
        album = "Sample Album",
        durationMs = 180000,
        mediaUrl = "https://example.com/song.mp3"
    )
)

// 播放队列
playerManager.playQueue(songs, startIndex = 0)

// 监听播放状态
lifecycleScope.launch {
    playerManager.playbackInfoFlow.collect { info ->
        println("Playing: ${info.isPlaying}")
        println("Position: ${info.positionMs}ms / ${info.durationMs}ms")
    }
}

// 播放控制
playerManager.pause()
playerManager.resume()
playerManager.next()
playerManager.previous()
playerManager.seekTo(30000) // 跳转到 30 秒

// 音量控制
playerManager.setVolume(80) // 设置音量为 80%

// 音效控制
playerManager.setSpeed(1.5f) // 1.5倍速
playerManager.setEqualizerPreset(AudioEffects.PRESETS.find { it.name == "Rock" }!!)

// 播放模式
playerManager.setShuffle(true) // 开启随机播放
playerManager.cycleRepeatMode() // 切换循环模式

// 队列管理
playerManager.addToQueue(newSong) // 添加到队列末尾
playerManager.addNext(newSong) // 添加到当前歌曲之后

// 清理资源
playerManager.release()
```

## 技术特性

✅ 协程友好的异步 API
✅ 使用 StateFlow 暴露播放状态
✅ 支持 WASAPI 独占模式（Windows 高品质音频输出）
✅ 完整的播放队列管理
✅ 随机播放历史记录（支持上一首）
✅ 三种循环模式（关闭/全部/单曲）
✅ 均衡器支持（14 种预设 + 自定义）
✅ 倍速播放（0.25x - 4.0x）
✅ 音量平衡控制
✅ 单例模式，全局访问

## 与 Android 版本对标

| 功能 | Android (ExoPlayer) | Desktop (libVLC) | 状态 |
|------|---------------------|------------------|------|
| 基础播放控制 | ✅ | ✅ | 完成 |
| 队列管理 | ✅ | ✅ | 完成 |
| 随机播放 | ✅ | ✅ | 完成 |
| 循环模式 | ✅ | ✅ | 完成 |
| 均衡器 | ✅ | ✅ | 完成 |
| 倍速播放 | ✅ | ✅ | 完成 |
| 音调控制 | ✅ | ⚠️ | 需要音频滤镜 |
| 音量控制 | ✅ | ✅ | 完成 |
| StateFlow 状态 | ✅ | ✅ | 完成 |
| WASAPI 独占 | ❌ | ✅ | Desktop 特性 |

## 下一步工作

1. **UI 集成** - 将播放器集成到 Compose Desktop UI
2. **持久化** - 保存播放队列和播放进度
3. **歌词支持** - 实现歌词加载和同步
4. **网络流媒体** - 测试各平台流媒体播放
5. **缓存管理** - 实现本地缓存机制

哼，这个基础框架已经非常完善了！本小姐的代码质量可是专业级别的呢！(￣▽￣)／
