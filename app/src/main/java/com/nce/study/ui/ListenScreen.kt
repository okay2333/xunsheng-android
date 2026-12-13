package com.nce.study.ui

import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import com.nce.study.data.DataRepository
import com.nce.study.data.LrcLine
import com.nce.study.data.StatsStore
import com.nce.study.data.fmtTime
import com.nce.study.data.parseLrc
import com.nce.study.player.PlayerHolder
import kotlinx.coroutines.delay
import kotlin.math.max

enum class LoopMode(val label: String) { BOOK("整课循环"), ONE("单句循环"), FOLLOW("跟读留白"), OFF("不循环") }
enum class SubMode(val label: String) { BOTH("中英"), EN("仅英"), ZH("仅中"), BLUR("模糊") }

private val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListenScreen(holder: PlayerHolder, store: StatsStore, prefs: SharedPreferences) {
    val ctx = LocalContext.current
    val nce = remember { DataRepository.nce(ctx) }
    val controller = holder.controller

    var lessonIndex by remember { mutableIntStateOf(prefs.getInt("lesson", 0).coerceIn(0, nce.units.size - 1)) }
    var lines by remember { mutableStateOf<List<LrcLine>>(emptyList()) }
    var currentIndex by remember { mutableIntStateOf(-1) }
    var isPlaying by remember { mutableStateOf(false) }
    var durationSec by remember { mutableDoubleStateOf(0.0) }
    var posSec by remember { mutableDoubleStateOf(0.0) }
    var loop by remember { mutableStateOf(LoopMode.valueOf(prefs.getString("loop", "BOOK") ?: "BOOK")) }
    var speed by remember { mutableStateOf(prefs.getFloat("speed", 1f)) }
    var sub by remember { mutableStateOf(SubMode.valueOf(prefs.getString("sub", "BOTH") ?: "BOTH")) }
    var showPicker by remember { mutableStateOf(false) }

    val listState = rememberLazyListState()
    val lesson = nce.units[lessonIndex]

    // 切换课文：准备媒体
    LaunchedEffect(controller, lessonIndex) {
        val c = controller ?: return@LaunchedEffect
        lines = parseLrc(lesson.lrc)
        currentIndex = -1
        posSec = 0.0
        durationSec = 0.0
        c.setMediaItem(MediaItem.fromUri(DataRepository.audioUrl(nce.base, lesson.file)))
        c.prepare()
        c.playbackParameters = PlaybackParameters(speed)
        c.playWhenReady = false
        prefs.edit().putInt("lesson", lessonIndex).apply()
    }

    // 播放状态监听
    androidx.compose.runtime.DisposableEffect(controller) {
        val c = controller
        if (c == null) return@DisposableEffect onDispose { }
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) { isPlaying = playing }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY && c.duration > 0) durationSec = c.duration / 1000.0
            }
        }
        c.addListener(listener)
        onDispose { c.removeListener(listener) }
    }

    // 计时 / 计数 / 循环控制
    LaunchedEffect(controller, loop, lessonIndex) {
        val c: MediaController = controller ?: return@LaunchedEffect
        var acc = 0.0
        var sessionSec = 0
        var counted = false
        while (true) {
            delay(300)
            if (c.isPlaying) {
                posSec = c.currentPosition / 1000.0
                if (c.duration > 0) durationSec = c.duration / 1000.0
                acc += 0.3
                if (acc >= 1.0) {
                    acc -= 1.0
                    store.addSecond(lessonIndex)
                    sessionSec++
                    if (sessionSec >= 5 && !counted) { store.addCount(lessonIndex); counted = true }
                }
                val idx = lines.indexOfLast { it.time <= posSec + 0.02 }
                if (idx != currentIndex) currentIndex = idx
                when (loop) {
                    LoopMode.ONE -> {
                        val l = lines.getOrNull(idx)
                        if (l != null && posSec >= l.end - 0.06) c.seekTo((l.time * 1000).toLong())
                    }
                    LoopMode.FOLLOW -> {
                        val l = lines.getOrNull(idx)
                        if (l != null && posSec >= l.end - 0.06) {
                            c.pause()
                            val stay = max(800L, ((l.end - l.time) * 1200).toLong())
                            delay(stay)
                            val next = lines.getOrNull(idx + 1)
                            if (next != null) { c.seekTo((next.time * 1000).toLong()); c.play() }
                            else { c.seekTo(0); c.play() }
                        }
                    }
                    else -> Unit
                }
            } else {
                if (sessionSec > 0) { sessionSec = 0; counted = false }
            }
        }
    }

    LaunchedEffect(currentIndex) {
        if (currentIndex >= 0) runCatching { listState.animateScrollToItem(currentIndex) }
    }

    Column(Modifier.fillMaxSize()) {

        // 顶栏
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { showPicker = true }) {
                Icon(Icons.Filled.Menu, contentDescription = "选课", tint = MaterialTheme.colorScheme.onSurface)
            }
            val parts = lesson.title.split(".", limit = 2)
            Text(
                pad2(lessonIndex + 1),
                color = Accent, fontSize = 20.sp, fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.width(8.dp))
            Text(
                parts.getOrElse(1) { lesson.title },
                fontSize = 15.sp, maxLines = 1, modifier = Modifier.weight(1f)
            )
            val st = store.lessonStat(lessonIndex)
            Text("${st.sec / 60}分·${st.count}次", fontSize = 12.sp, color = Dim)
        }

        // 字幕
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp, top = 4.dp)
        ) {
            itemsIndexed(lines) { i, line ->
                val active = i == currentIndex
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (active) Bg3 else Color.Transparent)
                        .clickable {
                            controller?.seekTo((line.time * 1000).toLong())
                            controller?.play()
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    if (sub != SubMode.ZH) {
                        Text(
                            line.en,
                            fontSize = 16.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (active) Color.White else Color(0xFFC6CDDB)
                        )
                    }
                    if (sub != SubMode.EN && line.zh.isNotEmpty()) {
                        Text(
                            line.zh,
                            fontSize = 13.sp,
                            color = if (sub == SubMode.BLUR) Dim.copy(alpha = 0.35f) else Dim,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                }
            }
        }

        // 控制区
        Surface(color = Color.Transparent) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                val total = max(durationSec, 0.1)
                Slider(
                    value = posSec.toFloat().coerceIn(0f, total.toFloat()),
                    onValueChange = { controller?.seekTo((it * 1000).toLong()) },
                    valueRange = 0f..total.toFloat()
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(fmtTime(posSec), fontSize = 11.sp, color = Dim)
                    Text(fmtTime(durationSec), fontSize = 11.sp, color = Dim)
                }
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ControlButton(Icons.Filled.SkipPrevious) {
                        val i = if (currentIndex > 0) currentIndex - 1 else 0
                        controller?.seekTo((lines[i].time * 1000).toLong())
                        controller?.play()
                    }
                    Spacer(Modifier.width(18.dp))
                    Box(
                        Modifier.size(64.dp).clip(CircleShape).background(Accent)
                            .clickable {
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
                    Spacer(Modifier.width(18.dp))
                    ControlButton(Icons.Filled.SkipNext) {
                        val i = (currentIndex + 1).coerceIn(0, max(0, lines.size - 1))
                        if (lines.isNotEmpty()) {
                            controller?.seekTo((lines[i].time * 1000).toLong())
                            controller?.play()
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MiniChip(loop.label) {
                        loop = LoopMode.entries[(loop.ordinal + 1) % LoopMode.entries.size]
                        prefs.edit().putString("loop", loop.name).apply()
                    }
                    MiniChip(formatSpeed(speed)) {
                        val i = (SPEEDS.indexOf(speed) + 1) % SPEEDS.size
                        speed = SPEEDS[i]
                        controller?.playbackParameters = PlaybackParameters(speed)
                        prefs.edit().putFloat("speed", speed).apply()
                    }
                    MiniChip(sub.label) {
                        sub = SubMode.entries[(sub.ordinal + 1) % SubMode.entries.size]
                        prefs.edit().putString("sub", sub.name).apply()
                    }
                }
            }
        }
    }

    if (showPicker) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showPicker = false },
            sheetState = sheetState,
            containerColor = Bg2
        ) {
            Text("选择课文", modifier = Modifier.padding(16.dp), fontWeight = FontWeight.SemiBold)
            LazyColumn(Modifier.fillMaxWidth()) {
                itemsIndexed(nce.units) { i, u ->
                    val parts = u.title.split(".", limit = 2)
                    val st = store.lessonStat(i)
                    Row(
                        Modifier.fillMaxWidth()
                            .background(if (i == lessonIndex) Accent.copy(alpha = 0.14f) else Color.Transparent)
                            .clickable { lessonIndex = i; showPicker = false }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(pad2(i + 1), fontSize = 12.sp, color = Dim, modifier = Modifier.width(30.dp))
                        Text(
                            parts.getOrElse(1) { u.title },
                            fontSize = 14.sp,
                            modifier = Modifier.weight(1f),
                            maxLines = 1
                        )
                        Text("${st.sec / 60}′", fontSize = 11.sp, color = Dim)
                    }
                }
            }
        }
    }
}

@Composable
private fun ControlButton(icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Box(
        Modifier.size(46.dp).clip(CircleShape).background(Bg3).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = Color(0xFFE8ECF4))
    }
}

@Composable
private fun MiniChip(text: String, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = Accent.copy(alpha = 0.14f),
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Text(
            text,
            fontSize = 12.sp,
            color = Color(0xFFCFD9FF),
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
        )
    }
}

private fun pad2(n: Int) = if (n < 10) "0$n" else "$n"

private fun formatSpeed(s: Float) = if (s % 1f == 0f) "${s.toInt()}×" else "${s}×"