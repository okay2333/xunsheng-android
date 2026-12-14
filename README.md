# 循声 · 新概念英语第二册 + 雅思词汇（Android）

**循声（XUNSHENG）** —— 一句一句，听到会。

Kotlin + Jetpack Compose 原生实现，功能与网页版一致，但多了后台 / 锁屏播放。
桌面图标：`app/src/main/res/mipmap-*/ic_launcher.png`（48/72/96/144/192）。


## 功能

- 新概念第二册 96 课，中英逐句字幕，点句播放、自动高亮滚动
- 循环：整课 / 单句 / 跟读留白 / 不循环；倍速 0.5×–2×；字幕四种模式
- 后台播放与锁屏控制：Media3 `ExoPlayer` + `MediaSessionService`
- 收听统计：按课、按天记录时长与次数，可手动改，每日目标环、连续天数
- 雅思词汇：22 话题 3671 词，音标 / 词性 / 释义 / 例句，系统 TTS 朗读，收藏与已学标记

## 工程结构

```
app/src/main/java/com/nce/study/
├── MainActivity.kt              入口 + 底部导航
├── data/
│   ├── Models.kt                数据模型（kotlinx.serialization）
│   ├── Lrc.kt                   LRC 字幕解析
│   ├── DataRepository.kt        读取 assets 里的课文与词库
│   └── StatsStore.kt            统计读写（SharedPreferences）
├── player/
│   ├── PlaybackService.kt       MediaSessionService + ExoPlayer
│   └── PlayerHolder.kt          MediaController 连接
└── ui/
    ├── Theme.kt                 深色配色
    ├── ListenScreen.kt          听课页（字幕 / 控制 / 选课）
    ├── VocabScreen.kt           词汇页
    └── StatsScreen.kt           统计页（可编辑）
app/src/main/assets/
├── nce2.json                    96 课字幕（含音频根地址）
└── words.json                   3671 词条
```

## 编译

需要 Android Studio（Ladybug 或更新，自带 JDK 17）与 Android SDK 34。

1. Android Studio → Open → 选本目录（`settings.gradle.kts` 所在目录）；
2. 等 Gradle Sync 完成（首次会下载 AGP、Compose、Media3 依赖）；
3. 连手机开 USB 调试 → Run，或 Build → Build APK(s)。

命令行（已装 SDK 时）：

```bash
export ANDROID_HOME=$HOME/Android/Sdk
./gradlew assembleDebug      # 产物：app/build/outputs/apk/debug/app-debug.apk
```

首次在本机执行需要生成 wrapper（仓库里没有二进制 jar）：

```bash
gradle wrapper --gradle-version 8.7
```

## 数据与口径

- 音频不打包，按 `base/{课名}.mp3` 从网络流式播放，需要联网；字幕、词库已内置。
- 时长口径：只有音频真正在播放时每秒 +1，暂停与缓冲不计。
- 次数口径：连续播放满 5 秒计 1 次，10 分钟内不重复计。
- 手动修改某一课的分钟 / 次数时，会同步修正「今天」的汇总，保证合计对得上。
- 统计只存本机 `SharedPreferences`，不联网、不上传。

## 已知限制（v1）

- 未做离线下载，音频依赖网络；下一步可加 ExoPlayer 的 `CacheDataSource` 做按课缓存。
- 未申请通知权限时，Android 13+ 锁屏控件可能不显示提示，需在系统设置里允许通知。
- 词库为英式音标（来源 ECDICT），少数缺音标的词条为空白。

## 版权

新概念音频与字幕来自第三方公开站点，词库来自公开个人项目，本项目仅供个人学习使用，不对外分发。