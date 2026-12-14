# 循声 · 新概念英语第二册 + 雅思词汇（Android）

**循声 / XUNSHENG** —— 一句一句，听到会。

Kotlin + Jetpack Compose 原生实现，与网页版（`../xunsheng-web`）同一套数据与功能，多了后台 / 锁屏播放。
应用名：循声　包名：`com.xunsheng.ce`　桌面图标：`app/src/main/res/mipmap-*/ic_launcher.png`（48/72/96/144/192）

## 功能

- 新概念第二册 96 课，中英逐句字幕，点句播放、自动高亮滚动
- **课头标题即下拉选课**：点标题弹出 1–96 课列表直接切换；左侧 ‹ › 切上一课 / 下一课
- 循环：整课循环 / 单句循环 / 跟读留白 / 不循环；单句循环锁定当前句反复播，跟读留白读完停一下再进下一句
- 倍速 0.5×–2×；字幕三档（中英 / 仅英 / 仅中），无模糊档
- 后台播放与锁屏控制：Media3 `ExoPlayer` + `MediaSessionService`，通知栏 / 锁屏显示封面 + 上一句 / 播放 / 下一句；点封面回到 App
- 自适应图标（Android 8+）：渐变底 + 白色字形，圆形 / 圆角 / 方形遮罩下都没有白边；旧系统降到圆角方图标
- 收听统计：四册分开记（一 / 二 / 三 / 四 tab），按「册-课」存；未记录的课也能「设置」手工填，或点「展开全部 N 课」一次列出；每日目标环、本周、连续天数；JSON 备份走剪贴板导出 / 导入
- 雅思词汇：22 话题 3671 词，**章节下拉带序号 1–22**，音标 / 词性 / 释义 / 例句，单词与例句分开朗读（TTS），中英模糊互背三档，收藏与已学标记

## 工程结构

```
app/src/main/java/com/xunsheng/ce/
├── MainActivity.kt              入口 + 底部导航（听课 / 词汇 / 统计）
├── data/
│   ├── Models.kt                数据模型（kotlinx.serialization）
│   ├── Lrc.kt                   LRC 字幕解析
│   ├── DataRepository.kt        assets 里的课文、词库、四册课名
│   └── StatsStore.kt            统计读写（SharedPreferences，按「册-课」）
├── player/
│   ├── PlaybackService.kt       MediaSessionService + ExoPlayer
│   └── PlayerHolder.kt          MediaController 连接
└── ui/
    ├── Theme.kt                 浅色配色（与网页版同色板）
    ├── ListenScreen.kt          听课页（字幕 / 控制 / 选课下拉）
    ├── VocabScreen.kt           词汇页（章节下拉 + 中英互背）
    └── StatsScreen.kt           统计页（四册 + 行内改数 + 备份）
app/src/main/assets/
├── nce2.json                    96 课字幕（含音频根地址）
├── words.json                   3671 词条
└── books.json                   四册课名（一 / 二 / 三 / 四）
```

## 编译

需要 Android Studio（Ladybug 或更新，自带 JDK 17）与 Android SDK 34。

1. Android Studio → Open → 选本目录（`settings.gradle.kts` 所在目录）；
2. 等 Gradle Sync 完成（首次会下载 AGP、Compose、Media3 依赖）；
3. 连手机开 USB 调试 → Run，或 Build → Build APK(s)。

命令行（已装 JDK 17 + SDK 34 + Gradle 8.7 时）：

```bash
export JAVA_HOME=/path/to/jdk17
export ANDROID_HOME=$HOME/Android/Sdk
echo "sdk.dir=$ANDROID_HOME" > local.properties
gradle assembleDebug      # 产物：app/build/outputs/apk/debug/app-debug.apk
```

仓库里没有 `gradle/wrapper/gradle-wrapper.jar`（二进制不便入库），首次可执行
`gradle wrapper --gradle-version 8.7` 生成，之后用 `./gradlew assembleDebug`。

## 数据与口径

- 音频不打包，按 `base/{课名}.mp3` 从网络流式播放，需要联网；字幕、词库、四册课名已内置。
- 时长口径：只有音频真正在播放时每秒 +1，暂停与缓冲不计；倍速按真实时钟算，不折算。
- 次数口径：连续播放满 5 秒计 1 次，10 分钟内不重复计。
- 手动改某一课的分钟 / 次数时，会同步修正「今天」的汇总，保证合计对得上。
- 统计只存本机 App 私有目录（`SharedPreferences`），不联网、不上传；卸载即清空，换机靠剪贴板备份。
- 一 / 三 / 四册不能播放（只有课名），这两册的时长次数请点「改」手工填。

## 已知限制（v1）

- 未做离线下载，音频依赖网络；下一步可加 ExoPlayer 的 `CacheDataSource` 做按课缓存。
- Android 13+ 首次启动会请求通知权限，拒绝后锁屏 / 通知栏不显示播放控制条，需去系统设置里允许「循声」通知。
- 中英互背的模糊效果在 Android 12+ 是真模糊，Android 11 及以下退化成淡化 + 轻点揭开。
- 词库为英式音标（来源 ECDICT），少数缺音标的词条为空白。

## 版权

新概念音频与字幕来自第三方公开站点，词库来自公开个人项目，本项目仅供个人学习使用，不对外分发。
