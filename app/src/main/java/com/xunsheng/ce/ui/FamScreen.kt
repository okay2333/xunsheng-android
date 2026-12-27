package com.xunsheng.ce.ui

import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.ClickableText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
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
import com.xunsheng.ce.data.Ecdict
import com.xunsheng.ce.data.FamAct
import com.xunsheng.ce.data.FamDownloads
import com.xunsheng.ce.data.FamDlState
import com.xunsheng.ce.data.FamEpisode
import com.xunsheng.ce.data.FamLib
import com.xunsheng.ce.data.FamProgress
import com.xunsheng.ce.data.FamRepo
import com.xunsheng.ce.data.LookupCache
import com.xunsheng.ce.data.LookupResult
import com.xunsheng.ce.data.OnlineDict
import com.xunsheng.ce.data.Speaker
import com.xunsheng.ce.data.StatsStore
import com.xunsheng.ce.data.fmtTime
import com.xunsheng.ce.player.LoopBus
import com.xunsheng.ce.player.PlayerHolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.max

/* ---------------- 精听：走遍美国 ---------------- */

object FamUiState {
    /** 当前打开的集 / 幕（-1 表示在精听首页）。切 tab 回来仍然停在播放页 */
    var openEp: Int = -1
    var openActIdx: Int = 0
}

enum class FamMode(val label: String, val code: Int) {
    ALL("整幕连播", LoopBus.FAM_ALL),
    LOOP("单句循环", LoopBus.FAM_LOOP),
    STEP("逐句过关", LoopBus.FAM_STEP)
}

enum class FamSub(val label: String) { BLIND("盲听"), EN("英文"), BOTH("双语") }

private val FAM_SPEEDS = listOf(0.75f, 1f, 1.25f, 1.5f)
private val FAM_TARGETS = listOf(1, 2, 3, 5)

@Composable
fun FamScreen(holder: PlayerHolder, store: StatsStore, speaker: Speaker) {
    val ctx = LocalContext.current
    val lib = remember { FamRepo.lib(ctx) }
    var ver by remember { mutableIntStateOf(0) }
    val openEp = FamUiState.openEp
    val openAct = FamUiState.openActIdx

    if (openEp < 0) {
        FamListScreen(
            lib = lib, ver = ver, onChanged = { ver++ },
            onOpen = { epId, actIdx ->
                FamUiState.openEp = epId
                FamUiState.openActIdx = actIdx
            }
        )
    } else {
        val ep = lib.episodes.firstOrNull { it.id == openEp }
        if (ep == null) {
            FamUiState.openEp = -1
        } else {
            FamPlayerScreen(
                ep = ep,
                actIdx = openAct.coerceIn(0, max(0, ep.acts.size - 1)),
                holder = holder, store = store, speaker = speaker,
                onBack = { FamUiState.openEp = -1 }
            )
        }
    }
}

/* ================= 精听首页：剧集列表 ================= */

@Composable
private fun FamListScreen(
    lib: FamLib,
    ver: Int,
    onChanged: () -> Unit,
    onOpen: (Int, Int) -> Unit
) {
    val ctx = LocalContext.current
    val episodes = lib.episodes
    val totalActs = remember(lib) { episodes.sumOf { it.acts.size } }

    LaunchedEffect(Unit) { FamDownloads.sync(ctx, lib) }

    val doneActs = episodes.sumOf { ep ->
        ep.acts.count { a ->
            FamDownloads.states[a.f]?.status == FamDownloads.DONE || FamRepo.isDone(ctx, a.f)
        }
    }
    val last = FamProgress.last(ctx)
    val lastEp = last?.let { l -> episodes.firstOrNull { it.id == l.first } }
    val totalLines = remember(lib) { FamProgress.totalLines(lib) }
    val totalDone = remember(ver) { FamProgress.totalDone(ctx, lib) }

    LazyColumn(
        Modifier.fillMaxSize().background(Bg),
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 26.dp)
    ) {
        /* 头部 */
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("精听", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Ink)
                    Text("走遍美国 Family Album U.S.A. · 26 集 ${totalActs} 幕 · 约 6 小时",
                        fontSize = 11.5.sp, color = Dim, modifier = Modifier.padding(top = 3.dp))
                }
            }
            Text("盲听 → 单句循环 → 看原文 → 逐句过关；点句中单词可查释义",
                fontSize = 11.sp, color = Dim2, modifier = Modifier.padding(top = 8.dp))
        }

        /* 继续上次 */
        if (last != null && lastEp != null) {
            val li = last.second.coerceIn(0, max(0, lastEp.acts.size - 1))
            val act = lastEp.acts.getOrNull(li)
            if (act != null) {
                item {
                    Spacer(Modifier.height(12.dp))
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Accent)
                            .clickable { onOpen(lastEp.id, li) }
                            .padding(horizontal = 14.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("继续上次", fontSize = 10.5.sp, color = Color.White.copy(alpha = 0.8f))
                            Text(
                                "EP ${"%02d".format(lastEp.id)} · Act ${FamRepo.roman(act.act)} · 第 ${last.third + 1} 句",
                                fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = Color.White,
                                modifier = Modifier.padding(top = 3.dp)
                            )
                            Text(lastEp.en + " " + lastEp.zh, fontSize = 11.sp,
                                color = Color.White.copy(alpha = 0.82f), modifier = Modifier.padding(top = 2.dp))
                        }
                        Text("▶", fontSize = 18.sp, color = Color.White)
                    }
                }
            }
        }

        /* 离线包概况 + 全部下载 */
        item {
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Bg2)
                    .border(1.dp, Line, RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("离线音频  $doneActs / $totalActs 幕", fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold, color = Ink)
                    Text("已精听 $totalDone / $totalLines 句 · 下载后可离线精听，支持暂停 / 续传",
                        fontSize = 10.5.sp, color = Dim2, modifier = Modifier.padding(top = 3.dp))
                }
                val allRun = FamDownloads.allRunning
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (allRun) AccentSoft else Bg3,
                    modifier = Modifier.clickable { FamDownloads.toggleAll(ctx, lib) }
                ) {
                    Text(
                        if (allRun) "暂停全部" else "全部下载",
                        fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Accent,
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp)
                    )
                }
            }
        }

        /* 剧集列表 */
        items(episodes, key = { it.id }) { ep ->
            EpisodeCard(lib = lib, ep = ep, ver = ver, onChanged = onChanged, onOpen = onOpen)
        }
    }
}

@Composable
private fun EpisodeCard(
    lib: FamLib,
    ep: FamEpisode,
    ver: Int,
    onChanged: () -> Unit,
    onOpen: (Int, Int) -> Unit
) {
    val ctx = LocalContext.current
    val states = FamDownloads.states
    val sts = ep.acts.map { a ->
        states[a.f] ?: FamDlState(if (FamRepo.isDone(ctx, a.f)) FamDownloads.DONE else FamDownloads.IDLE)
    }
    val n = ep.acts.size.coerceAtLeast(1)
    val doneN = sts.count { it.status == FamDownloads.DONE }
    val running = sts.any { it.status == FamDownloads.RUNNING }
    val anyErr = sts.any { it.status == FamDownloads.ERROR }
    val anyPaused = sts.any { it.status == FamDownloads.PAUSED }
    val pct = (sts.sumOf { s ->
        when (s.status) {
            FamDownloads.DONE -> 1.0
            FamDownloads.RUNNING -> if (s.total > 0) (s.got.toDouble() / s.total).coerceIn(0.0, 1.0) else 0.0
            else -> 0.0
        }
    } / n * 100).toInt()
    val allRun = FamDownloads.allRunning

    // 这一集已精听句数
    val (doneLines, allLines) = remember(ver, ep.id) {
        var d = 0; var t = 0
        ep.acts.forEach { a ->
            t += a.lines.size
            d += FamProgress.doneCount(ctx, ep.id, a.act, a.lines.size)
        }
        d to t
    }

    Column(
        Modifier.fillMaxWidth().padding(top = 10.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Bg2)
            .border(1.dp, Line, RoundedCornerShape(16.dp))
            .padding(horizontal = 13.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("EP ${"%02d".format(ep.id)}", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Accent)
            Spacer(Modifier.width(8.dp))
            Text(ep.en, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = Ink,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        }
        Row(Modifier.padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(ep.zh, fontSize = 11.5.sp, color = Dim)
            Spacer(Modifier.weight(1f))
            Text("已精听 $doneLines/$allLines 句", fontSize = 10.5.sp, color = Dim2)
        }

        /* 三幕 */
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            ep.acts.forEachIndexed { i, a ->
                val dn = remember(ver, ep.id, i) { FamProgress.doneCount(ctx, ep.id, a.act, a.lines.size) }
                val has = dn > 0
                Column(
                    Modifier.weight(1f)
                        .clip(RoundedCornerShape(11.dp))
                        .background(if (has) AccentSoft else Bg)
                        .border(1.dp, if (has) Accent.copy(alpha = 0.35f) else Line, RoundedCornerShape(11.dp))
                        .clickable { onOpen(ep.id, i) }
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Act ${FamRepo.roman(a.act)}", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold,
                            color = if (has) Accent else Ink)
                        Spacer(Modifier.weight(1f))
                        Text("${fmtTime(a.dur)}", fontSize = 9.5.sp, color = Dim2)
                    }
                    Text("$dn / ${a.lines.size} 句", fontSize = 10.5.sp,
                        color = if (has) Accent else Dim, modifier = Modifier.padding(top = 2.dp))
                }
            }
        }

        /* 下载控制 */
        Row(Modifier.fillMaxWidth().padding(top = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            val label = when {
                allRun -> if (doneN == n) "已离线 ✓" else "排队下载中…"
                running -> "下载中 $doneN/$n · $pct%"
                doneN == n -> "本集已离线 ✓"
                anyErr && !running -> "下载失败，点此重试"
                anyPaused || doneN > 0 -> "继续下载 $doneN/$n"
                else -> "下载本集（${n} 幕）"
            }
            val color = when {
                doneN == n -> Accent2
                anyErr && !running -> Danger
                else -> Accent
            }
            Row(
                Modifier.weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (doneN == n) Accent2Soft else Bg3)
                    .clickable(enabled = !allRun || doneN == n) {
                        if (doneN == n) return@clickable
                        FamDownloads.toggleEpisode(ctx, lib, ep)
                        onChanged()
                    }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(if (running) "⏸ " else "⬇ ", fontSize = 11.sp, color = color)
                Text(label, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = color)
            }
            if (running) {
                Spacer(Modifier.width(8.dp))
                Text("$pct%", fontSize = 11.sp, color = Dim)
            }
        }
    }
}

/* ================= 精听播放页 ================= */

@Composable
private fun FamPlayerScreen(
    ep: FamEpisode,
    actIdx: Int,
    holder: PlayerHolder,
    store: StatsStore,
    speaker: Speaker,
    onBack: () -> Unit
) {
    val ctx = LocalContext.current
    val act: FamAct = ep.acts[actIdx]
    val lines = act.lines
    val controller = holder.controller
    val setPrefs = remember { ctx.getSharedPreferences("settings", Context.MODE_PRIVATE) }

    var mode by remember {
        mutableStateOf(runCatching { FamMode.valueOf(setPrefs.getString("fam_mode", "STEP") ?: "STEP") }
            .getOrDefault(FamMode.STEP))
    }
    var target by remember { mutableIntStateOf(setPrefs.getInt("fam_target", 3).let { if (it in FAM_TARGETS) it else 3 }) }
    var speed by remember { mutableStateOf(setPrefs.getFloat("fam_speed", 1f).let { if (it in FAM_SPEEDS) it else 1f }) }
    var sub by remember {
        mutableStateOf(runCatching { FamSub.valueOf(setPrefs.getString("fam_sub", "BLIND") ?: "BLIND") }
            .getOrDefault(FamSub.BLIND))
    }
    var current by remember(act.f) {
        mutableIntStateOf(FamProgress.pos(ctx, ep.id, act.act).coerceIn(0, max(0, lines.lastIndex)))
    }
    var isPlaying by remember { mutableStateOf(false) }
    var posSec by remember { mutableDoubleStateOf(0.0) }
    var durSec by remember { mutableDoubleStateOf(act.dur) }
    var seekPreview by remember { mutableStateOf<Float?>(null) }
    var waiting by remember { mutableStateOf(false) }
    var finished by remember { mutableStateOf(false) }
    var errMsg by remember { mutableStateOf<String?>(null) }
    var doneVer by remember { mutableIntStateOf(0) }
    var popupWord by remember { mutableStateOf<String?>(null) }
    // 盲听档下，被点开过的句子
    val revealed = remember(act.f, sub) { mutableStateMapOf<Int, Boolean>() }
    val revealZh = remember(act.f, sub) { mutableStateMapOf<Int, Boolean>() }

    val bits = remember(doneVer, act.f) { FamProgress.bits(ctx, ep.id, act.act, lines.size) }
    val doneCount = bits.count { it }
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = max(0, current - 1)
    )

    /* 装载音频：同一幕切 tab 回来不重载（播放不中断） */
    LaunchedEffect(controller, ep.id, actIdx) {
        val c = controller ?: return@LaunchedEffect
        if (lines.isEmpty()) return@LaunchedEffect
        val starts = lines.map { it.s }.toLongArray()
        val ends = lines.map { it.e }.toLongArray()
        val sameLoaded = LoopBus.fam && LoopBus.famEp == ep.id && LoopBus.famAct == act.act &&
            c.mediaItemCount > 0
        LoopBus.fam = true
        LoopBus.famEp = ep.id
        LoopBus.famAct = act.act
        LoopBus.ends = ends
        LoopBus.loopTarget = target
        LoopBus.loopDone = 0
        LoopBus.update(mode.code, starts)
        LoopBus.anchor = current
        seekPreview = null
        waiting = false
        finished = false
        if (sameLoaded) {
            runCatching { c.playbackParameters = PlaybackParameters(speed) }
            posSec = c.currentPosition / 1000.0
            if (c.duration > 0) durSec = c.duration / 1000.0
            return@LaunchedEffect
        }
        // 有本地离线文件就播本地，否则先播远端镜像（同时在后台缓存到本地）
        val local = if (FamRepo.isDone(ctx, act.f)) FamRepo.file(ctx, act.f) else null
        val remote = FamRepo.urls(act.f).first()
        LoopBus.remoteUrl = remote
        LoopBus.remoteUrlAlt = null
        val meta = MediaMetadata.Builder()
            .setTitle("EP ${"%02d".format(ep.id)} · Act ${FamRepo.roman(act.act)}  ${ep.en}")
            .setArtist("循声 · 走遍美国")
            .setAlbumTitle("走遍美国 Family Album U.S.A. · ${ep.zh}")
            .setArtworkUri(Cover.uri(ctx))
            .build()
        c.setMediaItem(
            MediaItem.Builder()
                .setUri(local?.let { Uri.fromFile(it) } ?: Uri.parse(remote))
                .setMediaMetadata(meta)
                .build()
        )
        c.prepare()
        c.playbackParameters = PlaybackParameters(speed)
        c.playWhenReady = false
        posSec = lines.getOrNull(current)?.s?.div(1000.0) ?: 0.0
        runCatching { c.seekTo(lines.getOrNull(current)?.s ?: 0L) }
        // 后台缓存本幕音频，下次进就播本地
        FamDownloads.autoCache(ctx, act.f)
    }

    /* 播放器监听 & 服务事件 */
    DisposableEffect(controller) {
        val c = controller ?: return@DisposableEffect onDispose { }
        val l = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (playing) {
                    waiting = false
                    finished = false
                }
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) {
                    if (c.duration > 0) durSec = c.duration / 1000.0
                    errMsg = null
                }
            }
        }
        c.addListener(l)
        LoopBus.onFamEvent = { ev ->
            val idx = LoopBus.anchor.coerceIn(0, max(0, lines.lastIndex))
            if (ev == 0) {
                waiting = true
                current = idx
                FamProgress.markDone(ctx, ep.id, act.act, idx, lines.size)
                doneVer++
            } else if (ev == 1) {
                finished = true
            }
        }
        LoopBus.onError = { msg -> errMsg = msg }
        onDispose {
            c.removeListener(l)
            LoopBus.onFamEvent = null
            LoopBus.onError = null
        }
    }

    /* 计时 / 当前句高亮 */
    LaunchedEffect(controller, ep.id, actIdx, mode) {
        val c: MediaController = controller ?: return@LaunchedEffect
        while (true) {
            delay(200)
            if (c.isPlaying) {
                val pos = c.currentPosition / 1000.0
                posSec = pos
                if (c.duration > 0) durSec = c.duration / 1000.0
                val i = if (mode == FamMode.ALL) {
                    lines.indexOfLast { it.s <= (pos * 1000).toLong() + 60 }.coerceIn(0, max(0, lines.lastIndex))
                } else {
                    LoopBus.anchor.coerceIn(0, max(0, lines.lastIndex))
                }
                if (i != current) current = i
            }
        }
    }

    /* 当前句变了：记进度、滚动到可见第一位 */
    LaunchedEffect(current) {
        if (lines.isNotEmpty()) {
            FamProgress.setPos(ctx, ep.id, act.act, current)
            FamProgress.setLast(ctx, ep.id, actIdx, current)
            runCatching { listState.animateScrollToItem(max(0, current - 1)) }
        }
    }

    fun jumpTo(i: Int, play: Boolean = true) {
        if (lines.isEmpty()) return
        val idx = i.coerceIn(0, lines.lastIndex)
        current = idx
        LoopBus.anchor = idx
        LoopBus.loopDone = 0
        waiting = false
        finished = false
        controller?.seekTo(lines[idx].s)
        if (play) controller?.play()
    }

    fun applyMode(m: FamMode) {
        mode = m
        setPrefs.edit().putString("fam_mode", m.name).apply()
        LoopBus.mode = m.code
        LoopBus.anchor = current
        LoopBus.loopDone = 0
        waiting = false
        finished = false
        if (m != FamMode.ALL && controller?.isPlaying == true) {
            controller?.seekTo(lines.getOrNull(current)?.s ?: 0L)
        }
    }

    fun togglePlay() {
        val c = controller ?: return
        if (c.isPlaying) {
            c.pause()
            return
        }
        if (finished) {
            finished = false
            jumpTo(0)
            return
        }
        LoopBus.anchor = current
        LoopBus.loopDone = 0
        waiting = false
        c.play()
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().background(Bg)) {

            /* ---------- 顶栏 ---------- */
            Row(
                Modifier.fillMaxWidth().padding(start = 6.dp, end = 12.dp, top = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier.size(38.dp).clip(RoundedCornerShape(50)).clickable {
                        controller?.pause()
                        LoopBus.mode = LoopBus.OFF
                        onBack()
                    },
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = Ink) }

                Column(Modifier.weight(1f)) {
                    Text(
                        "EP ${"%02d".format(ep.id)} · Act ${FamRepo.roman(act.act)} · ${ep.en}",
                        fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = Ink,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        "${ep.zh} · 第 ${current + 1}/${lines.size} 句 · 已精听 $doneCount/${lines.size} 句",
                        fontSize = 11.sp, color = Dim, modifier = Modifier.padding(top = 2.dp),
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
                // 本幕缓存状态
                val dl = FamDownloads.states[act.f]
                val dlLabel = when {
                    FamRepo.isDone(ctx, act.f) -> "离线 ✓"
                    dl?.status == FamDownloads.RUNNING && dl.total > 0 ->
                        "缓存 ${(dl.got * 100 / dl.total).toInt()}%"
                    dl?.status == FamDownloads.RUNNING -> "缓存中…"
                    dl?.status == FamDownloads.ERROR -> "重试缓存"
                    else -> "缓存"
                }
                Text(
                    dlLabel, fontSize = 10.5.sp, color = if (FamRepo.isDone(ctx, act.f)) Accent2 else Accent,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(Bg3)
                        .clickable {
                            if (!FamRepo.isDone(ctx, act.f)) FamDownloads.autoCache(ctx, act.f)
                        }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }

            /* ---------- 播放失败 ---------- */
            errMsg?.let { msg ->
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFFFFF1F0))
                        .clickable {
                            errMsg = null
                            val c = controller ?: return@clickable
                            val remote = FamRepo.urls(act.f).first()
                            LoopBus.remoteUrl = remote
                            c.setMediaItem(MediaItem.fromUri(remote))
                            c.prepare()
                            c.seekTo(lines.getOrNull(current)?.s ?: 0L)
                            c.play()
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

            /* ---------- 字幕档位 ---------- */
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FamSub.entries.forEach { s ->
                    val on = s == sub
                    Text(
                        s.label, fontSize = 12.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (on) Color.White else Body,
                        modifier = Modifier.clip(RoundedCornerShape(50))
                            .background(if (on) Accent else Bg3)
                            .clickable {
                                sub = s
                                setPrefs.edit().putString("fam_sub", s.name).apply()
                                revealed.clear(); revealZh.clear()
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
                Spacer(Modifier.weight(1f))
                if (sub == FamSub.BLIND) {
                    Text("点句子显示原文", fontSize = 10.5.sp, color = Dim2)
                }
            }

            /* ---------- 句子列表 ---------- */
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 10.dp),
                contentPadding = PaddingValues(top = 2.dp, bottom = 18.dp)
            ) {
                itemsIndexed(lines) { i, line ->
                    val active = i == current
                    val done = i < bits.size && bits[i]
                    val showEn = sub != FamSub.BLIND || revealed[i] == true
                    val showZh = when (sub) {
                        FamSub.BOTH -> true
                        FamSub.EN -> revealZh[i] == true
                        FamSub.BLIND -> revealed[i] == true
                    }
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 2.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (active) AccentSoft else Color.Transparent)
                            .clickable {
                                if (sub == FamSub.BLIND && revealed[i] != true) {
                                    revealed[i] = true
                                } else {
                                    jumpTo(i)
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 9.dp)
                    ) {
                        Row(verticalAlignment = Alignment.Top) {
                            Text("${i + 1}", fontSize = 10.5.sp, color = Dim2,
                                modifier = Modifier.padding(top = 4.dp, end = 8.dp).width(22.dp))
                            Box(Modifier.weight(1f)) {
                                if (showEn) {
                                    ClickableText(
                                        text = AnnotatedString(line.en),
                                        style = TextStyle(
                                            fontSize = 15.5.sp,
                                            lineHeight = 22.sp,
                                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (active) Ink else Body
                                        ),
                                        onClick = { off ->
                                            wordAt(line.en, off)?.let { w -> popupWord = w }
                                        }
                                    )
                                } else {
                                    Box(
                                        Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .clickable { revealed[i] = true }
                                            .then(
                                                if (Build.VERSION.SDK_INT >= 31) Modifier.blur(11.dp)
                                                else Modifier.alpha(0.10f)
                                            )
                                    ) {
                                        Text(
                                            line.en,
                                            fontSize = 15.5.sp,
                                            lineHeight = 22.sp,
                                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (active) Ink else Body
                                        )
                                    }
                                }
                            }
                            // 已听懂勾选
                            Box(
                                Modifier.padding(start = 6.dp).size(24.dp).clip(CircleShape)
                                    .background(if (done) Accent2 else Bg3)
                                    .clickable {
                                        FamProgress.toggle(ctx, ep.id, act.act, i, lines.size)
                                        doneVer++
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(if (done) "✓" else "", fontSize = 12.sp, color = Color.White,
                                    fontWeight = FontWeight.Bold)
                            }
                        }
                        if (showZh && line.zh.isNotEmpty()) {
                            Text(
                                line.zh,
                                fontSize = 12.5.sp,
                                color = if (active) Accent else Dim,
                                modifier = Modifier.padding(start = 30.dp, top = 3.dp)
                            )
                        } else if (sub == FamSub.EN && !showZh) {
                            Text(
                                "译",
                                fontSize = 10.5.sp, color = Dim2,
                                modifier = Modifier.padding(start = 30.dp, top = 4.dp)
                                    .clip(RoundedCornerShape(50)).background(Bg3)
                                    .clickable { revealZh[i] = true }
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }

            /* ---------- 底部控制区 ---------- */
            Surface(color = Bg2, shadowElevation = 10.dp) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {

                    if (waiting) {
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 4.dp)
                                .clip(RoundedCornerShape(12.dp)).background(AccentSoft)
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("这一句已播 $target 遍，听清了吗？", fontSize = 12.sp, color = Ink,
                                modifier = Modifier.weight(1f))
                            Btn("↻ 再听一遍", primary = false) {
                                waiting = false
                                LoopBus.loopDone = 0
                                controller?.seekTo(lines.getOrNull(current)?.s ?: 0L)
                                controller?.play()
                            }
                            Spacer(Modifier.width(6.dp))
                            Btn("下一步 →", primary = true) {
                                jumpTo(current + 1)
                            }
                        }
                    }
                    if (finished) {
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 4.dp)
                                .clip(RoundedCornerShape(12.dp)).background(Accent2Soft)
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("本幕播完 ✓", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Ink,
                                modifier = Modifier.weight(1f))
                            Btn("↻ 再来一遍", primary = false) {
                                finished = false
                                jumpTo(0)
                            }
                            Spacer(Modifier.width(6.dp))
                            Btn("返回列表", primary = true) {
                                controller?.pause()
                                LoopBus.mode = LoopBus.OFF
                                onBack()
                            }
                        }
                    }

                    val total = max(durSec, 0.1).toFloat()
                    Slider(
                        value = (seekPreview ?: posSec.toFloat()).coerceIn(0f, total),
                        onValueChange = { seekPreview = it },
                        onValueChangeFinished = {
                            val v = seekPreview
                            seekPreview = null
                            if (v != null) {
                                val ms = (v * 1000).toLong()
                                controller?.seekTo(ms)
                                posSec = v.toDouble()
                                val i = lines.indexOfLast { it.s <= ms + 60 }.coerceIn(0, max(0, lines.lastIndex))
                                current = i
                                LoopBus.anchor = i
                                LoopBus.loopDone = 0
                                waiting = false
                                finished = false
                            }
                        },
                        valueRange = 0f..total,
                        colors = SliderDefaults.colors(
                            thumbColor = Accent, activeTrackColor = Accent, inactiveTrackColor = Line
                        )
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(fmtTime(seekPreview?.toDouble() ?: posSec), fontSize = 11.sp, color = Dim)
                        Text(fmtTime(durSec), fontSize = 11.sp, color = Dim)
                    }

                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RoundBtn(Icons.Filled.SkipPrevious, 46) { jumpTo(current - 1) }
                        Spacer(Modifier.width(20.dp))
                        Box(
                            Modifier.size(62.dp).clip(CircleShape).background(Accent).clickable { togglePlay() },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = "播放", tint = Color.White, modifier = Modifier.size(30.dp)
                            )
                        }
                        Spacer(Modifier.width(20.dp))
                        RoundBtn(Icons.Filled.SkipNext, 46) {
                            // 「下一句」永远有下一句可跳（最后一句回到本句起播）
                            jumpTo(current + 1)
                        }
                    }

                    Row(
                        Modifier.fillMaxWidth().padding(bottom = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FamMode.entries.forEach { m ->
                            val on = m == mode
                            Text(
                                m.label, fontSize = 11.5.sp,
                                fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (on) Accent else Body,
                                modifier = Modifier.clip(RoundedCornerShape(9.dp))
                                    .background(if (on) AccentSoft else Bg3)
                                    .clickable { applyMode(m) }
                                    .padding(horizontal = 9.dp, vertical = 7.dp)
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        if (mode != FamMode.ALL) {
                            Text(
                                if (target >= 5) "5 遍" else "$target 遍",
                                fontSize = 11.5.sp, color = Accent, fontWeight = FontWeight.Medium,
                                modifier = Modifier.clip(RoundedCornerShape(9.dp)).background(Bg3)
                                    .clickable {
                                        val i = (FAM_TARGETS.indexOf(target) + 1) % FAM_TARGETS.size
                                        target = FAM_TARGETS[i]
                                        LoopBus.loopTarget = target
                                        LoopBus.loopDone = 0
                                        setPrefs.edit().putInt("fam_target", target).apply()
                                    }
                                    .padding(horizontal = 9.dp, vertical = 7.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(
                            if (speed % 1f == 0f) "${speed.toInt()}×" else "${speed}×",
                            fontSize = 11.5.sp, color = Accent, fontWeight = FontWeight.Medium,
                            modifier = Modifier.clip(RoundedCornerShape(9.dp)).background(Bg3)
                                .clickable {
                                    val i = (FAM_SPEEDS.indexOf(speed) + 1) % FAM_SPEEDS.size
                                    speed = FAM_SPEEDS[i]
                                    controller?.playbackParameters = PlaybackParameters(speed)
                                    setPrefs.edit().putFloat("fam_speed", speed).apply()
                                }
                                .padding(horizontal = 9.dp, vertical = 7.dp)
                        )
                    }
                }
            }
        }

        /* 查词弹层 */
        popupWord?.let { w ->
            FamWordPopup(raw = w, speaker = speaker, onClose = { popupWord = null })
        }
    }
}

/* ---------------- 小控件 ---------------- */

@Composable
private fun RoundBtn(icon: androidx.compose.ui.graphics.vector.ImageVector, size: Int, onClick: () -> Unit) {
    Box(
        Modifier.size(size.dp).clip(CircleShape).background(Bg3).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Icon(icon, contentDescription = null, tint = Body, modifier = Modifier.size(22.dp)) }
}

@Composable
private fun Btn(text: String, primary: Boolean = false, onClick: () -> Unit) {
    Text(
        text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
        color = if (primary) Color.White else Accent,
        modifier = Modifier.clip(RoundedCornerShape(9.dp))
            .background(if (primary) Accent else Bg2)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp)
    )
}

/* ---------------- 句子点词：取点击位置的单词 ---------------- */

private val WORD_RE = Regex("[A-Za-z][A-Za-z'\\u2019\\-]*")

private fun wordAt(text: String, offset: Int): String? {
    for (m in WORD_RE.findAll(text)) {
        if (offset in m.range) return m.value.trim('\'', '\u2019', '-').ifEmpty { null }
    }
    return null
}

/* ---------------- 查词弹层（复用离线词典 / 在线兜底） ---------------- */

private sealed interface FamPopState {
    object Loading : FamPopState
    data class Ok(val r: LookupResult, val from: String) : FamPopState
    data class Err(val msg: String) : FamPopState
}

@Composable
private fun FamWordPopup(raw: String, speaker: Speaker, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var state by remember(raw) { mutableStateOf<FamPopState>(FamPopState.Loading) }
    val word = remember(raw) {
        raw.trim().trim { c -> !c.isLetter() && c != '\'' && c != '\u2019' && c != '-' }
    }

    LaunchedEffect(raw) {
        state = withContext(Dispatchers.IO) {
            DataRepository.findWord(ctx, word)?.let { w ->
                val m = if (w.zh.isNotBlank()) listOf(w.pos to w.zh) else emptyList()
                return@withContext FamPopState.Ok(LookupResult(w.head, ipa = w.ipa, meanings = m), "词库")
            }
            LookupCache.get(ctx, word)?.let { return@withContext FamPopState.Ok(it, "本机缓存") }
            Ecdict.lookup(ctx, word)?.let { return@withContext FamPopState.Ok(it, "离线词典") }
            OnlineDict.lookup(word)?.let {
                LookupCache.put(ctx, it)
                return@withContext FamPopState.Ok(it, "在线词典")
            }
            FamPopState.Err("离线词典里没有这个词，网络词典也没查到")
        }
    }

    Box(
        Modifier.fillMaxSize().background(Color(0x40000000))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onClose() },
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            Modifier.fillMaxWidth().padding(10.dp)
                .clip(RoundedCornerShape(20.dp)).background(Bg2)
                .border(1.dp, Line, RoundedCornerShape(20.dp))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .padding(horizontal = 18.dp, vertical = 15.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(word, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Ink)
                Spacer(Modifier.width(10.dp))
                Surface(
                    shape = RoundedCornerShape(8.dp), color = AccentSoft,
                    modifier = Modifier.clickable { speaker.word(word) }
                ) { Text("🔊", fontSize = 14.sp, modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)) }
                Spacer(Modifier.weight(1f))
                Text("关闭", fontSize = 12.sp, color = Dim2, modifier = Modifier.clickable { onClose() })
            }
            when (val s = state) {
                FamPopState.Loading -> Text("查询中…", fontSize = 12.5.sp, color = Accent,
                    modifier = Modifier.padding(top = 12.dp))
                is FamPopState.Err -> Text(s.msg, fontSize = 12.5.sp, color = Danger, lineHeight = 18.sp,
                    modifier = Modifier.padding(top = 12.dp))
                is FamPopState.Ok -> {
                    val r = s.r
                    if (r.ipa.isNotBlank()) Text(r.ipa, fontSize = 13.sp, color = Accent2,
                        modifier = Modifier.padding(top = 5.dp))
                    if (r.meanings.isEmpty() && r.translation.isBlank()) {
                        Text("没查到释义", fontSize = 12.5.sp, color = Dim, modifier = Modifier.padding(top = 9.dp))
                    }
                    r.meanings.forEach { (p, m) ->
                        Row(Modifier.padding(top = 7.dp)) {
                            if (p.isNotBlank()) Text("$p ", fontSize = 13.sp, color = Warn,
                                fontWeight = FontWeight.SemiBold)
                            Text(m, fontSize = 13.5.sp, color = Body, lineHeight = 20.sp)
                        }
                    }
                    if (r.translation.isNotBlank() && r.meanings.isEmpty()) {
                        Text(r.translation, fontSize = 14.sp, color = Body, modifier = Modifier.padding(top = 8.dp))
                    }
                    Text("来源：${s.from}", fontSize = 10.5.sp, color = Dim2,
                        modifier = Modifier.padding(top = 8.dp))
                }
            }
        }
    }
}