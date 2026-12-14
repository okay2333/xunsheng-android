package com.xunsheng.ce.ui

import android.content.SharedPreferences
import androidx.compose.foundation.background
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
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
import com.xunsheng.ce.player.PlayerHolder
import kotlinx.coroutines.delay
import kotlin.math.max

enum class LoopMode(val label: String) {
    BOOK("整课循环"), ONE("单句循环"), FOLLOW("跟读留白"), OFF("不循环")
}

/** 字幕三态：中英 / 仅英 / 仅中（不再有模糊档） */
enum class SubMode(val label: String) { BOTH("中英"), EN("仅英"), ZH("仅中") }

private val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)

@Composable
fun ListenScreen(holder: PlayerHolder, store: StatsStore, prefs: SharedPreferences) {
    val ctx = LocalContext.current
    val nce = remember { DataRepository.nce(ctx) }
    val controller = holder.controller

    var lessonIndex by remember {
        mutableIntStateOf(prefs.getInt("lesson", 0).coerceIn(0, max(0, nce.units.size - 1)))
    }
    var lines by remember { mutableStateOf<List<LrcLine>>(emptyList()) }
    var currentIndex by remember { mutableIntStateOf(-1) }
    /** 单句循环 / 跟读留白锁定的那一句 */
    var anchor by remember { mutableIntStateOf(0) }
    var isPlaying by remember { mutableStateOf(false) }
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

    val loopNow = rememberUpdatedState(loop)
    val listState = rememberLazyListState()
    val lesson = nce.units.getOrNull(lessonIndex)

    // 换课：重设音源与字幕
    LaunchedEffect(controller, lessonIndex) {
        val c = controller ?: return@LaunchedEffect
        val u = nce.units.getOrNull(lessonIndex) ?: return@LaunchedEffect
        lines = parseLrc(u.lrc)
        currentIndex = -1
        anchor = 0
        posSec = 0.0
        durationSec = 0.0
        seekPreview = null
        // 带上标题 / 副标题 / 封面，锁屏和通知栏才有像网易云那样的媒体卡片
        val meta = MediaMetadata.Builder()
            .setTitle("第 ${pad2(lessonIndex + 1)} 课  ${DataRepository.shortTitle(u.title)}")
            .setArtist("循声 · 新概念英语第二册")
            .setAlbumTitle("第 ${lessonIndex + 1} 课 / 共 ${nce.units.size} 课")
            .setArtworkUri(Cover.uri(ctx))
            .build()
        c.setMediaItem(
            MediaItem.Builder()
                .setUri(DataRepository.audioUrl(nce.base, u.file))
                .setMediaMetadata(meta)
                .build()
        )
        c.prepare()
        c.playbackParameters = PlaybackParameters(speed)
        c.playWhenReady = false
        prefs.edit().putInt("lesson", lessonIndex).apply()
    }

    DisposableEffect(controller) {
        val c = controller ?: return@DisposableEffect onDispose { }
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY && c.duration > 0) {
                    durationSec = c.duration / 1000.0
                }
                if (state == Player.STATE_ENDED) {
                    when (loopNow.value) {
                        LoopMode.BOOK, LoopMode.FOLLOW -> {
                            anchor = 0
                            c.seekTo(0)
                            c.play()
                        }
                        else -> Unit
                    }
                }
            }
        }
        c.addListener(listener)
        onDispose { c.removeListener(listener) }
    }

    // 计时 / 计数 / 循环推进
    LaunchedEffect(controller, lessonIndex) {
        val c: MediaController = controller ?: return@LaunchedEffect
        var acc = 0.0
        var sessionSec = 0
        var counted = false
        while (true) {
            delay(200)
            if (c.isPlaying) {
                val pos = c.currentPosition / 1000.0
                posSec = pos
                if (c.duration > 0) durationSec = c.duration / 1000.0
                acc += 0.2
                if (acc >= 1.0) {
                    acc -= 1.0
                    store.addSecond(2, lessonIndex)
                    sessionSec++
                    if (sessionSec >= 5 && !counted) {
                        store.addCount(2, lessonIndex)
                        counted = true
                    }
                }
                when (loop) {
                    LoopMode.ONE -> {
                        val a = lines.getOrNull(anchor)
                        if (a != null) {
                            val end = if (anchor + 1 < lines.size) lines[anchor + 1].time
                            else if (c.duration > 0) c.duration / 1000.0 else a.time + 8
                            if (pos >= end - 0.06 || pos < a.time - 0.4) {
                                c.seekTo((a.time * 1000).toLong())
                            }
                            if (currentIndex != anchor) currentIndex = anchor
                        }
                    }
                    LoopMode.FOLLOW -> {
                        val a = lines.getOrNull(anchor)
                        if (a != null) {
                            val end = if (anchor + 1 < lines.size) lines[anchor + 1].time
                            else if (c.duration > 0) c.duration / 1000.0 else a.time + 8
                            if (currentIndex != anchor) currentIndex = anchor
                            if (pos >= end - 0.06) {
                                c.pause()
                                val stay = max(800L, ((end - a.time) * 1200).toLong())
                                delay(stay)
                                anchor = if (anchor + 1 < lines.size) anchor + 1 else 0
                                lines.getOrNull(anchor)?.let { c.seekTo((it.time * 1000).toLong()) }
                                currentIndex = anchor
                                c.play()
                            }
                        }
                    }
                    else -> {
                        val i = lines.indexOfLast { it.time <= pos + 0.02 }
                        if (i != currentIndex) currentIndex = i
                    }
                }
            } else {
                if (sessionSec > 0) {
                    sessionSec = 0
                    counted = false
                }
            }
        }
    }

    LaunchedEffect(currentIndex) {
        if (currentIndex >= 0) runCatching { listState.animateScrollToItem(max(0, currentIndex - 1)) }
    }

    Column(Modifier.fillMaxSize().background(Bg)) {

        /* ---------- 课头：课号 + 标题下拉（直接选课）+ 前后课 ---------- */
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(pad2(lessonIndex + 1), color = Accent, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(8.dp))
                    Box {
                        Row(
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { lessonMenu = true }
                                .padding(end = 2.dp),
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
                            nce.units.forEachIndexed { i, u ->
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
                val st = store.lessonStat(2, lessonIndex)
                Text(
                    "已听 ${st.sec / 60} 分钟 · ${st.count} 次",
                    fontSize = 11.sp, color = Dim,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
            IconButton(
                onClick = {
                    lessonIndex = (lessonIndex - 1 + nce.units.size) % nce.units.size
                },
                enabled = nce.units.isNotEmpty()
            ) { Icon(Icons.Filled.ChevronLeft, "上一课", tint = Dim) }
            IconButton(
                onClick = { lessonIndex = (lessonIndex + 1) % max(1, nce.units.size) },
                enabled = nce.units.isNotEmpty()
            ) { Icon(Icons.Filled.ChevronRight, "下一课", tint = Dim) }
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
                            anchor = i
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
                                anchor = i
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
                            anchor = i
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
                            anchor = i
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
                        if (loop == LoopMode.ONE) {
                            lines.getOrNull(anchor)?.let {
                                controller?.seekTo((it.time * 1000).toLong())
                                currentIndex = anchor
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
