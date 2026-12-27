package com.xunsheng.ce.ui

import android.content.SharedPreferences
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import kotlinx.coroutines.flow.collect
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import com.xunsheng.ce.data.Cover
import com.xunsheng.ce.data.DataRepository
import com.xunsheng.ce.data.LrcLine
import com.xunsheng.ce.data.StatsStore
import com.xunsheng.ce.data.fmtTime
import com.xunsheng.ce.data.parseLrc
import com.xunsheng.ce.player.LoopBus
import com.xunsheng.ce.player.PlayerHolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.max

enum class LoopMode(val label: String) {
    BOOK("整课循环"), ONE("单句循环"), FOLLOW("跟读留白"), OFF("不循环");

    val code: Int
        get() = when (this) {
            BOOK -> LoopBus.BOOK
            ONE -> LoopBus.ONE
            FOLLOW -> LoopBus.FOLLOW
            OFF -> LoopBus.OFF
        }
}

/** 字幕三态：中英 / 仅英 / 仅中（不再有模糊档） */
enum class SubMode(val label: String) { BOTH("中英"), EN("仅英"), ZH("仅中") }

private val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)

/** 字幕列表的滚动现场：同一册同一课切到别的 tab 再回来，不回到顶部 */
object ListenUiState {
    var book: Int = -1
    var lesson: Int = -1
    var firstIndex: Int = 0
    var firstOffset: Int = 0
}

@Composable
fun ListenScreen(
    holder: PlayerHolder,
    store: StatsStore,
    prefs: SharedPreferences,
    book: Int,
    onBookChange: (Int) -> Unit
) {
    val ctx = LocalContext.current
    val units = remember(book) { DataRepository.units(ctx, book) }
    val bookName = remember(book) { DataRepository.bookName(ctx, book) }
    val controller = holder.controller

    // 每册各自记自己上到第几课
    var lessonIndex by remember(book) {
        mutableIntStateOf(
            prefs.getInt("lesson_$book", 0).coerceIn(0, max(0, units.size - 1))
        )
    }
    var lines by remember { mutableStateOf<List<LrcLine>>(emptyList()) }
    var currentIndex by remember { mutableIntStateOf(-1) }
    /** 单句循环 / 跟读留白锁定的那一句 */
    var anchor by remember { mutableIntStateOf(0) }
    var isPlaying by remember { mutableStateOf(false) }
    var errMsg by remember { mutableStateOf<String?>(null) }
    var durationSec by remember { mutableDoubleStateOf(0.0) }
    var posSec by remember { mutableDoubleStateOf(0.0) }
    var seekPreview by remember { mutableStateOf<Float?>(null) }
    var loop by remember {
        mutableStateOf(runCatching { LoopMode.valueOf(prefs.getString("loop", "BOOK") ?: "BOOK") }
            .getOrDefault(LoopMode.BOOK))
    }
    var speed by remember { mutableStateOf(prefs.getFloat("speed", 1f)) }
    var sub by remember {
        mutableStateOf(runCatching { SubMode.valueOf(prefs.getString("sub", "BOTH") ?: "BOTH") }
            .getOrDefault(SubMode.BOTH))
    }
    var lessonMenu by remember { mutableStateOf(false) }
    var showGuide by remember { mutableStateOf(GuideUiState.open) }

    // 任何「跳到某一句」的动作都要同步给服务，单句循环才不会跑到别的句
    val lockTo: (Int) -> Unit = { i -> anchor = i; LoopBus.anchor = i }
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex =
            if (ListenUiState.book == book && ListenUiState.lesson == lessonIndex) ListenUiState.firstIndex else 0,
        initialFirstVisibleItemScrollOffset =
            if (ListenUiState.book == book && ListenUiState.lesson == lessonIndex) ListenUiState.firstOffset else 0
    )
    val lesson = units.getOrNull(lessonIndex)

    // 换了课/换了册：登记新现场并把列表归零（切 tab 回来时条件不成立 → 保留恢复的位置）
    LaunchedEffect(book, lessonIndex) {
        if (ListenUiState.book != book || ListenUiState.lesson != lessonIndex) {
            ListenUiState.book = book
            ListenUiState.lesson = lessonIndex
            ListenUiState.firstIndex = 0
            ListenUiState.firstOffset = 0
            listState.scrollToItem(0)
        }
    }
    // 滚动时实时记下位置
    LaunchedEffect(listState) {
        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
            .collect { (i, o) ->
                ListenUiState.firstIndex = i
                ListenUiState.firstOffset = o
            }
    }

    // 换课：重设音源与字幕（同一课切 tab 回来不重载，播放不中断）
    LaunchedEffect(controller, book, lessonIndex) {
        val c = controller ?: return@LaunchedEffect
        val u = units.getOrNull(lessonIndex) ?: return@LaunchedEffect
        lines = parseLrc(u.lrc)
        seekPreview = null
        // 精听（走遍美国）的音频也装在同一个播放器里，必须连带判断 fam，否则会把精听音频误当成课文
        val sameAsLoaded = !LoopBus.fam && LoopBus.book == book && LoopBus.loadedLesson == lessonIndex
        LoopBus.lesson = lessonIndex
        if (sameAsLoaded && c.mediaItemCount > 0) {
            // 已经装着这一课：只把句子表同步过去，别动播放进度
            LoopBus.update(loop.code, lines.map { (it.time * 1000).toLong() }.toLongArray())
            posSec = c.currentPosition / 1000.0
            if (c.duration > 0) durationSec = c.duration / 1000.0
            return@LaunchedEffect
        }
        LoopBus.fam = false
        LoopBus.ends = LongArray(0)
        currentIndex = -1
        anchor = 0
        posSec = 0.0
        durationSec = 0.0
        // 带上标题 / 副标题 / 封面，锁屏和通知栏才有像网易云那样的媒体卡片
        val meta = MediaMetadata.Builder()
            .setTitle("第 ${pad2(lessonIndex + 1)} 课  ${DataRepository.shortTitle(u.title)}")
            .setArtist("循声 · 新概念英语$bookName")
            .setAlbumTitle("$bookName 第 ${lessonIndex + 1} 课 / 共 ${units.size} 课")
            .setArtworkUri(Cover.uri(ctx))
            .build()
        // 有本地缓存就播文件（seek 零延迟），没有先用在线地址，随后后台补缓存
        // 自建镜像优先（原 nce.mleo.site 已经不再提供音频），再回落 GitHub Pages / 老源站
        val remote = DataRepository.nceMirror(book, lessonIndex + 1)
        LoopBus.remoteUrl = remote
        LoopBus.remoteUrlAlt = DataRepository.nceMirrorPages(book, lessonIndex + 1)
        val local = DataRepository.cachedAudio(ctx, book, u.file)
        c.setMediaItem(
            MediaItem.Builder()
                .setUri(local?.let { Uri.fromFile(it) } ?: Uri.parse(remote))
                .setMediaMetadata(meta)
                .build()
        )
        c.prepare()
        c.playbackParameters = PlaybackParameters(speed)
        c.playWhenReady = false
        LoopBus.update(loop.code, lines.map { (it.time * 1000).toLong() }.toLongArray())
        LoopBus.anchor = 0
        LoopBus.book = book
        LoopBus.loadedLesson = lessonIndex
        prefs.edit().putInt("lesson_$book", lessonIndex).apply()
    }

    // 首次打开一课时把整课 mp3 拉进缓存，后面循环 / 拖动都不走网络
    LaunchedEffect(book, lessonIndex) {
        val u = units.getOrNull(lessonIndex) ?: return@LaunchedEffect
        if (DataRepository.cachedAudio(ctx, book, u.file) != null) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            DataRepository.downloadAudio(
                ctx, book, DataRepository.nceMirror(book, lessonIndex + 1), u.file
            )
        }
    }

    DisposableEffect(controller) {
        val c = controller ?: return@DisposableEffect onDispose { }
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) {
                    if (c.duration > 0) durationSec = c.duration / 1000.0
                    errMsg = null      // 播上了就把上次的报错条收掉
                }
                // 循环回卷统一由 PlaybackService 处理（界面关掉也照常循环）
            }
        }
        c.addListener(listener)
        // 跟读留白由服务推进 anchor，回写给界面做高亮
        LoopBus.onAnchor = { i ->
            anchor = i
            currentIndex = i
        }
        LoopBus.onError = { msg -> errMsg = msg }
        onDispose {
            c.removeListener(listener)
            LoopBus.onAnchor = null
            LoopBus.onError = null
        }
    }

    // 计时 / 计数 / 循环推进
    LaunchedEffect(controller, lessonIndex) {
        val c: MediaController = controller ?: return@LaunchedEffect
        while (true) {
            delay(200)
            if (c.isPlaying) {
                val pos = c.currentPosition / 1000.0
                posSec = pos
                if (c.duration > 0) durationSec = c.duration / 1000.0
                val i = lines.indexOfLast { it.time <= pos + 0.02 }
                // 单句 / 跟读时高亮锁在 anchor 上，不跟着播放时间前移
                val shown = if (loop == LoopMode.ONE || loop == LoopMode.FOLLOW) anchor else i
                if (shown != currentIndex) currentIndex = shown
            }
        }
    }

    LaunchedEffect(currentIndex) {
        if (currentIndex >= 0) runCatching { listState.animateScrollToItem(max(0, currentIndex - 1)) }
    }

    if (showGuide) {
        GuideScreen(initialLesson = lessonIndex + 1, prefs = prefs, onBack = { GuideUiState.open = false; showGuide = false })
        return
    }

    Column(Modifier.fillMaxSize().background(Bg)) {

        /* ---------- 课头：册名 + 课号 + 标题下拉（直接选课）+ 前后课 ---------- */
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        bookName,
                        fontSize = 11.sp,
                        color = Dim2,
                        modifier = Modifier.padding(end = 6.dp)
                    )
                    Text(pad2(lessonIndex + 1), color = Accent, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(8.dp))
                    Box {
                        Row(
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(AccentSoft)
                                .clickable { lessonMenu = true }
                                .padding(start = 8.dp, end = 4.dp, top = 3.dp, bottom = 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                DataRepository.shortTitle(lesson?.title ?: ""),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Icon(
                                Icons.Filled.ArrowDropDown, contentDescription = "选择课文",
                                tint = Dim, modifier = Modifier.size(20.dp)
                            )
                        }
                        DropdownMenu(
                            expanded = lessonMenu,
                            onDismissRequest = { lessonMenu = false },
                            modifier = Modifier.width(300.dp).heightIn(max = 420.dp)
                        ) {
                            units.forEachIndexed { i, u ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            "${pad2(i + 1)}  ${DataRepository.shortTitle(u.title)}",
                                            fontSize = 13.sp,
                                            fontWeight = if (i == lessonIndex) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (i == lessonIndex) Accent else Body,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    onClick = {
                                        lessonMenu = false
                                        if (i != lessonIndex) lessonIndex = i
                                    }
                                )
                            }
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val st = store.lessonStat(book, lessonIndex)
                    Text(
                        "已听 ${st.sec / 60} 分钟 · ${st.count} 次",
                        fontSize = 11.sp, color = Dim,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    // 「自学导读」入口：打开当前课的自学导读全文（课文详注/语法/词汇/答案）
                    Row(
                        Modifier.padding(top = 2.dp)
                            .clip(RoundedCornerShape(50))
                            .background(AccentSoft)
                            .clickable { GuideUiState.enter(lessonIndex + 1); showGuide = true }
                            .padding(start = 8.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("导读", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Accent)
                        Icon(
                            Icons.Filled.ChevronRight, contentDescription = "自学导读",
                            tint = Accent, modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
            IconButton(
                onClick = {
                    lessonIndex = (lessonIndex - 1 + units.size) % max(1, units.size)
                },
                enabled = units.isNotEmpty()
            ) { Icon(Icons.Filled.ChevronLeft, "上一课", tint = Dim) }
            IconButton(
                onClick = { lessonIndex = (lessonIndex + 1) % max(1, units.size) },
                enabled = units.isNotEmpty()
            ) { Icon(Icons.Filled.ChevronRight, "下一课", tint = Dim) }
        }

        /* ---------- 播放失败提示（缓存坏了 / 网络断了） ---------- */
        errMsg?.let { msg ->
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFFFFF1F0))
                    .clickable {
                        errMsg = null
                        controller?.let { c ->
                            val u = units.getOrNull(lessonIndex)
                            if (u != null) {
                                DataRepository.dropCache(ctx, book, u.file)
                                LoopBus.remoteUrl = DataRepository.audioUrl(DataRepository.base(ctx), u.file)
                                c.setMediaItem(
                                    androidx.media3.common.MediaItem.fromUri(LoopBus.remoteUrl!!)
                                )
                                c.prepare()
                                c.play()
                            }
                        }
                    }
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("⚠", fontSize = 12.sp, color = Color(0xFFD14343))
                Spacer(Modifier.width(7.dp))
                Text(msg, fontSize = 12.sp, color = Color(0xFFD14343), modifier = Modifier.weight(1f))
                Text("重试", fontSize = 12.sp, color = Accent, fontWeight = FontWeight.SemiBold)
            }
        }

        /* ---------- 字幕 ---------- */
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 10.dp),
            contentPadding = PaddingValues(top = 4.dp, bottom = 20.dp)
        ) {
            itemsIndexed(lines) { i, line ->
                val active = i == currentIndex
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 2.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (active) AccentSoft else Color.Transparent)
                        .clickable {
                            lockTo(i)
                            currentIndex = i
                            controller?.seekTo((line.time * 1000).toLong())
                            controller?.play()
                        }
                        .padding(horizontal = 12.dp, vertical = 9.dp)
                ) {
                    if (sub != SubMode.ZH) {
                        Text(
                            line.en,
                            fontSize = 15.5.sp,
                            lineHeight = 22.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (active) Ink else Body
                        )
                    }
                    if (sub != SubMode.EN && line.zh.isNotEmpty()) {
                        Text(
                            line.zh,
                            fontSize = 12.5.sp,
                            color = if (active) Accent else Dim,
                            modifier = Modifier.padding(top = 3.dp)
                        )
                    }
                }
            }
        }

        /* ---------- 播放器 ---------- */
        Surface(color = Bg2, shadowElevation = 10.dp) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                val total = max(durationSec, 0.1).toFloat()
                Slider(
                    value = (seekPreview ?: posSec.toFloat()).coerceIn(0f, total),
                    onValueChange = { seekPreview = it },
                    onValueChangeFinished = {
                        val v = seekPreview
                        seekPreview = null
                        if (v != null) {
                            controller?.seekTo((v * 1000).toLong())
                            posSec = v.toDouble()
                            val i = lines.indexOfLast { it.time <= v + 0.02 }
                            if (i >= 0) {
                                lockTo(i)
                                currentIndex = i
                            }
                        }
                    },
                    valueRange = 0f..total,
                    colors = SliderDefaults.colors(
                        thumbColor = Accent,
                        activeTrackColor = Accent,
                        inactiveTrackColor = Line
                    )
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(fmtTime(seekPreview?.toDouble() ?: posSec), fontSize = 11.sp, color = Dim)
                    Text(fmtTime(durationSec), fontSize = 11.sp, color = Dim)
                }
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RoundButton(Icons.Filled.SkipPrevious, 46) {
                        val i = if (currentIndex > 0) currentIndex - 1 else 0
                        lines.getOrNull(i)?.let {
                            lockTo(i)
                            currentIndex = i
                            controller?.seekTo((it.time * 1000).toLong())
                            controller?.play()
                        }
                    }
                    Spacer(Modifier.width(20.dp))
                    Box(
                        Modifier.size(62.dp).clip(CircleShape).background(Accent).clickable {
                            val c = controller ?: return@clickable
                            if (c.isPlaying) c.pause() else c.play()
                        },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = "播放",
                            tint = Color.White,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                    Spacer(Modifier.width(20.dp))
                    RoundButton(Icons.Filled.SkipNext, 46) {
                        val i = (currentIndex + 1).coerceIn(0, max(0, lines.size - 1))
                        lines.getOrNull(i)?.let {
                            lockTo(i)
                            currentIndex = i
                            controller?.seekTo((it.time * 1000).toLong())
                            controller?.play()
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Chip(loop.label) {
                        loop = LoopMode.entries[(loop.ordinal + 1) % LoopMode.entries.size]
                        prefs.edit().putString("loop", loop.name).apply()
                        anchor = if (currentIndex >= 0) currentIndex else 0
                        LoopBus.update(loop.code, lines.map { (it.time * 1000).toLong() }.toLongArray())
                        LoopBus.anchor = anchor
                        if (loop == LoopMode.ONE) {
                            lines.getOrNull(anchor)?.let {
                                controller?.seekTo((it.time * 1000).toLong())
                                currentIndex = anchor
                                controller?.play()
                            }
                        }
                    }
                    Chip(formatSpeed(speed)) {
                        val i = (SPEEDS.indexOf(speed) + 1) % SPEEDS.size
                        speed = SPEEDS[i]
                        controller?.playbackParameters = PlaybackParameters(speed)
                        prefs.edit().putFloat("speed", speed).apply()
                    }
                    Chip(sub.label) {
                        sub = SubMode.entries[(sub.ordinal + 1) % SubMode.entries.size]
                        prefs.edit().putString("sub", sub.name).apply()
                    }
                }
            }
        }
    }
}

@Composable
private fun RoundButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    size: Int,
    onClick: () -> Unit
) {
    Box(
        Modifier.size(size.dp).clip(CircleShape).background(Bg3).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = Body, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun Chip(text: String, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = Bg3,
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Text(
            text,
            fontSize = 12.sp,
            color = Accent,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp)
        )
    }
}

private fun pad2(n: Int) = if (n < 10) "0$n" else "$n"

private fun formatSpeed(s: Float) = if (s % 1f == 0f) "${s.toInt()}×" else "${s}×"
