@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.xunsheng.ce.ui

import android.app.Activity
import android.content.Context
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.ClickableText
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Translate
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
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
import com.xunsheng.ce.data.FamDlState
import com.xunsheng.ce.data.FamDownloads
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
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/* ================= 精听：资源库 → 教材 → 播放页 ================= */

object FamUiState {
    /** 0 = 资源库  1 = 剧集列表  2 = 精听播放页 */
    var screen by mutableIntStateOf(0)
    var openEp by mutableIntStateOf(-1)
    var openActIdx by mutableIntStateOf(0)
}

enum class FamMode(val label: String, val code: Int) {
    ALL("连播", LoopBus.FAM_ALL),
    ACT("整幕循环", LoopBus.FAM_ACT),
    LOOP("单句循环", LoopBus.FAM_LOOP),
    STEP("逐句过关", LoopBus.FAM_STEP)
}

enum class FamSub(val label: String) { BLIND("盲听"), EN("英文"), BOTH("双语") }

enum class FamView(val label: String, val hint: String) { LYRICS("歌词", "歌词"), CARD("单句", "单句") }

/** 逐句过关：一句播完后停顿几秒再自动进下一句，给跟读和回忆留时间 */

private val FAM_SPEEDS = listOf(0.5f, 0.6f, 0.75f, 0.9f, 1f, 1.1f, 1.25f, 1.5f)

@Composable
fun FamScreen(holder: PlayerHolder, store: StatsStore, speaker: Speaker) {
    val ctx = LocalContext.current
    val lib = remember { FamRepo.lib(ctx) }
    var ver by remember { mutableIntStateOf(0) }
    val bump: () -> Unit = { ver++ }
    val scr = FamUiState.screen

    // 系统返回键：播放页 → 剧集列表 → 资源库，逐层退，退出时才交给系统
    BackHandler(enabled = scr > 0) {
        if (scr == 2) {
            holder.controller?.pause()
            LoopBus.mode = LoopBus.OFF
        }
        FamUiState.screen = scr - 1
    }

    when (scr) {
        0 -> FamLibraryScreen(
            lib = lib, ver = ver,
            onOpenBook = { FamUiState.screen = 1 }
        )
        1 -> FamEpisodeScreen(
            lib = lib, ver = ver, onChanged = bump,
            onBack = { FamUiState.screen = 0 },
            onOpen = { epId, actIdx ->
                FamUiState.openEp = epId
                FamUiState.openActIdx = actIdx
                FamUiState.screen = 2
            }
        )
        else -> {
            val ep = lib.episodes.firstOrNull { it.id == FamUiState.openEp }
            if (ep == null || ep.acts.isEmpty()) {
                FamUiState.screen = 1
            } else {
                FamPlayerScreen(
                    ep = ep,
                    actIdx = FamUiState.openActIdx.coerceIn(0, ep.acts.size - 1),
                    holder = holder, store = store, speaker = speaker,
                    onBack = { FamUiState.screen = 1 },
                    onSwitchAct = { i -> FamUiState.openActIdx = i }
                )
            }
        }
    }
}

/* ================= 一、资源库 ================= */

@Composable
private fun FamLibraryScreen(
    lib: FamLib,
    ver: Int,
    onOpenBook: () -> Unit
) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { FamDownloads.sync(ctx, lib) }

    val totalActs = remember(lib) { lib.episodes.sumOf { it.acts.size } }
    val totalLines = remember(lib) { FamProgress.totalLines(lib) }
    val doneLines = remember(ver) { FamProgress.totalDone(ctx, lib) }
    val doneActs = lib.episodes.sumOf { e ->
        e.acts.count { a ->
            FamDownloads.states[a.f]?.status == FamDownloads.DONE || FamRepo.isDone(ctx, a.f)
        }
    }
    val last = FamProgress.last(ctx)
    val hasLast = last != null && lib.episodes.any { it.id == last.first }

    LazyColumn(
        Modifier.fillMaxSize().background(Bg),
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 26.dp)
    ) {
        item {
            Text("精听", fontSize = 23.sp, fontWeight = FontWeight.Bold, color = Ink)
            Text("挑一段材料，一句一句抠到听懂",
                fontSize = 11.5.sp, color = Dim, modifier = Modifier.padding(top = 4.dp))
        }

        if (hasLast) {
            val l = last!!
            val ep = lib.episodes.first { it.id == l.first }
            val act = ep.acts.getOrNull(l.second.coerceIn(0, max(0, ep.acts.size - 1))) ?: ep.acts.first()
            item {
                Spacer(Modifier.height(14.dp))
                Row(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Accent)
                        .clickable {
                            FamUiState.openEp = ep.id
                            FamUiState.openActIdx = ep.acts.indexOf(act)
                            FamUiState.screen = 2
                        }
                        .padding(horizontal = 15.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("继续上次", fontSize = 10.5.sp, color = Color.White.copy(alpha = 0.82f))
                        Text(
                            "EP ${p2(ep.id)} · Act ${FamRepo.roman(act.act)} · 第 ${l.third + 1} 句",
                            fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color.White,
                            modifier = Modifier.padding(top = 3.dp)
                        )
                        Text(ep.en, fontSize = 11.sp, color = Color.White.copy(alpha = 0.85f),
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 2.dp))
                    }
                    Box(
                        Modifier.size(38.dp).clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.18f)),
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.size(22.dp)) }
                }
            }
        }

        item {
            Spacer(Modifier.height(20.dp))
            SectionLabel("教材")
            Spacer(Modifier.height(8.dp))
            BookCard(
                title = "走遍美国",
                subtitle = "Family Album U.S.A.",
                meta = "26 集 · $totalActs 幕 · 约 6 小时",
                letter = "FA",
                progressText = "已精听 $doneLines / $totalLines 句 · 离线 $doneActs / $totalActs 幕",
                pct = if (totalLines > 0) doneLines.toFloat() / totalLines else 0f,
                onClick = onOpenBook
            )
        }

        item {
            Spacer(Modifier.height(18.dp))
            SectionLabel("更多资源")
            Spacer(Modifier.height(8.dp))
            ComingCard("导入本地音频", "自己的 MP3 + 字幕文件，直接变成精听材料", "计划中")
            Spacer(Modifier.height(8.dp))
            ComingCard("新概念课文精听", "用已下载的四册课文音频做逐句精听", "计划中")
        }

        item {
            Spacer(Modifier.height(16.dp))
            Text(
                "精听的规范做法：先盲听一遍抓大意 → 逐句反复听到每个词都清楚 → 看原文核对 → 生词点一下就查 → 过关后再整幕连播。",
                fontSize = 10.5.sp, color = Dim2, lineHeight = 16.sp
            )
        }
    }
}

@Composable
private fun BookCard(
    title: String,
    subtitle: String,
    meta: String,
    letter: String,
    progressText: String,
    pct: Float,
    onClick: () -> Unit
) {
    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Bg2)
            .border(1.dp, Line, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(48.dp).clip(RoundedCornerShape(13.dp)).background(Accent),
                contentAlignment = Alignment.Center
            ) { Text(letter, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color.White) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, color = Ink)
                Text(subtitle, fontSize = 11.sp, color = Dim, modifier = Modifier.padding(top = 2.dp))
                Text(meta, fontSize = 10.5.sp, color = Dim2, modifier = Modifier.padding(top = 2.dp))
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Dim2)
        }
        Spacer(Modifier.height(11.dp))
        Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50)).background(Line)) {
            Box(
                Modifier.fillMaxWidth(pct.coerceIn(0f, 1f)).height(4.dp)
                    .clip(RoundedCornerShape(50)).background(Accent)
            )
        }
        Text(progressText, fontSize = 10.5.sp, color = Dim2, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun ComingCard(title: String, desc: String, tag: String) {
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Bg2)
            .border(1.dp, Line, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = Body)
            Text(desc, fontSize = 10.5.sp, color = Dim2, modifier = Modifier.padding(top = 3.dp))
        }
        Text(
            tag, fontSize = 10.sp, color = Dim2,
            modifier = Modifier.clip(RoundedCornerShape(50)).background(Bg3)
                .padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(text, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = Dim2)
}

/* ================= 二、剧集列表 ================= */

@Composable
private fun FamEpisodeScreen(
    lib: FamLib,
    ver: Int,
    onChanged: () -> Unit,
    onBack: () -> Unit,
    onOpen: (Int, Int) -> Unit
) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { FamDownloads.sync(ctx, lib) }
    val episodes = lib.episodes
    val totalActs = remember(lib) { episodes.sumOf { it.acts.size } }
    val doneActs = episodes.sumOf { e ->
        e.acts.count { a ->
            FamDownloads.states[a.f]?.status == FamDownloads.DONE || FamRepo.isDone(ctx, a.f)
        }
    }
    val allRun = FamDownloads.allRunning

    LazyColumn(Modifier.fillMaxSize().background(Bg), contentPadding = PaddingValues(bottom = 26.dp)) {
        item {
            Row(
                Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier.size(38.dp).clip(CircleShape).clickable { onBack() },
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = Ink) }
                Column(Modifier.weight(1f)) {
                    Text("走遍美国", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Ink)
                    Text("Family Album U.S.A. · 26 集 $totalActs 幕",
                        fontSize = 11.sp, color = Dim, modifier = Modifier.padding(top = 2.dp))
                }
            }
        }

        item {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)
                    .clip(RoundedCornerShape(14.dp)).background(Bg2)
                    .border(1.dp, Line, RoundedCornerShape(14.dp))
                    .padding(horizontal = 13.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("离线音频  $doneActs / $totalActs 幕", fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold, color = Ink)
                    Text("下载后可离线精听 · 支持暂停与断点续传",
                        fontSize = 10.5.sp, color = Dim2, modifier = Modifier.padding(top = 3.dp))
                }
                Text(
                    if (allRun) "暂停全部" else "全部下载",
                    fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Accent,
                    modifier = Modifier.clip(RoundedCornerShape(10.dp))
                        .background(if (allRun) AccentSoft else Bg3)
                        .clickable { FamDownloads.toggleAll(ctx, lib); onChanged() }
                        .padding(horizontal = 11.dp, vertical = 7.dp)
                )
            }
        }

        items(episodes, key = { it.id }) { ep ->
            Box(Modifier.padding(horizontal = 14.dp)) {
                EpisodeCard(lib = lib, ep = ep, onOpen = onOpen)
            }
        }
    }
}

@Composable
private fun EpisodeCard(
    lib: FamLib,
    ep: FamEpisode,
    onOpen: (Int, Int) -> Unit
) {
    val ctx = LocalContext.current
    val states = FamDownloads.states
    val n = ep.acts.size.coerceAtLeast(1)
    val sts = ep.acts.map { a ->
        states[a.f] ?: FamDlState(if (FamRepo.isDone(ctx, a.f)) FamDownloads.DONE else FamDownloads.IDLE)
    }
    val doneN = sts.count { it.status == FamDownloads.DONE }
    val running = sts.any { it.status == FamDownloads.RUNNING }
    val anyErr = sts.any { it.status == FamDownloads.ERROR }
    val allRun = FamDownloads.allRunning
    val pct = (sts.sumOf { s ->
        when (s.status) {
            FamDownloads.DONE -> 1.0
            FamDownloads.RUNNING -> if (s.total > 0) (s.got.toDouble() / s.total).coerceIn(0.0, 1.0) else 0.0
            else -> 0.0
        }
    } / n * 100).toInt()

    var doneAll = 0
    var linesAll = 0
    ep.acts.forEach { a ->
        linesAll += a.lines.size
        doneAll += FamProgress.doneCount(ctx, ep.id, a.act, a.lines.size)
    }

    Column(
        Modifier.fillMaxWidth().padding(top = 10.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Bg2)
            .border(1.dp, Line, RoundedCornerShape(16.dp))
            .padding(horizontal = 13.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("EP ${p2(ep.id)}", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = Accent)
            Spacer(Modifier.width(8.dp))
            Text(ep.en, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = Ink,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        }
        Row(Modifier.padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(ep.zh, fontSize = 11.5.sp, color = Dim, modifier = Modifier.weight(1f))
            Text("已精听 $doneAll / $linesAll 句", fontSize = 10.5.sp, color = Dim2)
        }

        Row(
            Modifier.fillMaxWidth().padding(top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            ep.acts.forEachIndexed { i, a ->
                val dn = FamProgress.doneCount(ctx, ep.id, a.act, a.lines.size)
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
                        Text("Act ${FamRepo.roman(a.act)}", fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold, color = if (has) Accent else Ink)
                        Spacer(Modifier.weight(1f))
                        Text(fmtTime(a.dur), fontSize = 9.5.sp, color = Dim2)
                    }
                    Text("$dn / ${a.lines.size} 句", fontSize = 10.5.sp,
                        color = if (has) Accent else Dim, modifier = Modifier.padding(top = 2.dp))
                }
            }
        }

        val label = when {
            doneN == n -> "本集已离线"
            allRun -> "排队下载中…"
            running -> "下载中 $pct%"
            anyErr -> "下载失败，点此重试"
            doneN > 0 -> "继续下载 $doneN / $n"
            else -> "下载本集"
        }
        val color = when {
            doneN == n -> Accent2
            anyErr && !running -> Danger
            else -> Accent
        }
        Text(
            label, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = color,
            modifier = Modifier.padding(top = 9.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(if (doneN == n) Accent2Soft else Bg3)
                .clickable(enabled = doneN != n && !allRun) {
                    FamDownloads.toggleEpisode(ctx, lib, ep)
                }
                .padding(horizontal = 10.dp, vertical = 6.dp)
        )
    }
}

/* ================= 三、精听播放页 ================= */

@Composable
private fun FamPlayerScreen(
    ep: FamEpisode,
    actIdx: Int,
    holder: PlayerHolder,
    store: StatsStore,
    speaker: Speaker,
    onBack: () -> Unit,
    onSwitchAct: (Int) -> Unit
) {
    val ctx = LocalContext.current
    val act: FamAct = ep.acts[actIdx]
    val lines = act.lines
    val controller = holder.controller
    val setPrefs = remember { ctx.getSharedPreferences("settings", Context.MODE_PRIVATE) }

    var mode by remember {
        mutableStateOf(
            runCatching { FamMode.valueOf(setPrefs.getString("fam_mode", "STEP") ?: "STEP") }
                .getOrDefault(FamMode.STEP)
        )
    }
    var speed by remember {
        mutableStateOf(setPrefs.getFloat("fam_speed", 1f).let { if (it in FAM_SPEEDS) it else 1f })
    }
    var sub by remember {
        mutableStateOf(
            runCatching { FamSub.valueOf(setPrefs.getString("fam_sub", "BLIND") ?: "BLIND") }
                .getOrDefault(FamSub.BLIND)
        )
    }
    var current by remember(act.f) {
        mutableIntStateOf(FamProgress.pos(ctx, ep.id, act.act).coerceIn(0, max(0, lines.lastIndex)))
    }
    var isPlaying by remember { mutableStateOf(false) }
    var posSec by remember { mutableDoubleStateOf(0.0) }
    var durSec by remember { mutableDoubleStateOf(act.dur) }
    var seekPreview by remember { mutableStateOf<Float?>(null) }
    var waiting by remember { mutableStateOf(false) }
    /** 逐句过关：本句临时语速（0f = 用全局语速 speed）；离开这句自动恢复全局语速 */
    var lineSpeed by remember { mutableStateOf(0f) }
    /** 逐句过关：这一句已经听了几遍（每读完一遍 +1） */
    var playedNow by remember { mutableIntStateOf(0) }
    var finished by remember { mutableStateOf(false) }
    var errMsg by remember { mutableStateOf<String?>(null) }
    var doneVer by remember { mutableIntStateOf(0) }
    var popupWord by remember { mutableStateOf<String?>(null) }
    var view by remember {
        mutableStateOf(
            runCatching { FamView.valueOf(setPrefs.getString("fam_view", "LYRICS") ?: "LYRICS") }
                .getOrDefault(FamView.LYRICS)
        )
    }
    /** 跳过片头（对话前的背景音），默认开启；片尾照常播 */
    var skipEdge by remember { mutableStateOf(setPrefs.getBoolean("fam_skip_edge", true)) }
    /** 复读区间：起点 A / 终点 B 的句子下标（-1 未选 / 未选完），以及是否正在区间内循环 */
    var selA by remember(act.f) { mutableIntStateOf(-1) }
    var selB by remember(act.f) { mutableIntStateOf(-1) }
    var rangeLoop by remember(act.f) { mutableStateOf(false) }
    /** 角色扮演：我自己读的角色名（空 = 关闭，整幕连播/整幕循环时生效） */
    var role by remember(act.f) { mutableStateOf("") }
    /** 角色扮演：轮到我读的句子下标 + 倒计时秒数 */
    var myTurn by remember { mutableIntStateOf(-1) }
    var myLeft by remember { mutableIntStateOf(0) }
    val revealed = remember(act.f, sub) { mutableStateMapOf<Int, Boolean>() }
    val revealZh = remember(act.f, sub) { mutableStateMapOf<Int, Boolean>() }
    val bits = remember(doneVer, act.f) { FamProgress.bits(ctx, ep.id, act.act, lines.size) }
    val doneCount = bits.count { it }

    val listState = rememberLazyListState(initialFirstVisibleItemIndex = max(0, current - 1))
    val pagerState = rememberPagerState(initialPage = current, pageCount = { lines.size })

    /* 本幕可扮演的角色：按台词量从多到少，至少 3 句，最多 4 个（A / B / C / D） */
    val roles = remember(act.f) {
        lines.filter { it.sp.isNotEmpty() }
            .groupingBy { it.sp }.eachCount()
            .entries.sortedByDescending { it.value }
            .filter { it.value >= 3 }.take(4).map { it.key }
    }

    /* 屏幕常亮：手放桌上跟读时不想屏幕灭 */
    DisposableEffect(Unit) {
        val win = (ctx as? Activity)?.window
        win?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { win?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    /* 装载音频：同一幕切 tab 回来不重载，播放不中断 */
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
        LoopBus.sps = lines.map { it.sp }.toTypedArray()
        LoopBus.skipEdge = skipEdge
        LoopBus.loopTarget = 1      // 逐句过关：每句只自动播一遍，之后由用户决定再听还是下一句
        LoopBus.loopDone = 0
        LoopBus.holdUntil = 0
        LoopBus.update(mode.code, starts)
        LoopBus.anchor = current
        seekPreview = null
        waiting = false
        finished = false
        lineSpeed = 0f
        playedNow = 0
        myTurn = -1
        LoopBus.roleHandled = -1
        LoopBus.roleListen = -1
        if (sameLoaded) {
            runCatching { c.playbackParameters = PlaybackParameters(speed) }
            posSec = (c.currentPosition / 1000.0).coerceAtLeast(0.0)
            if (c.duration > 0) durSec = c.duration / 1000.0
            return@LaunchedEffect
        }
        val local = if (FamRepo.isDone(ctx, act.f)) FamRepo.file(ctx, act.f) else null
        val remote = FamRepo.urls(act.f).first()
        LoopBus.remoteUrl = remote
        LoopBus.remoteUrlAlt = null
        val meta = MediaMetadata.Builder()
            .setTitle("EP ${p2(ep.id)} · Act ${FamRepo.roman(act.act)}  ${ep.en}")
            .setArtist("循声 · 走遍美国")
            .setAlbumTitle("走遍美国 · ${ep.zh}")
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
        // 跳过片头：从第一句对白开始；关掉时从文件头（含片头背景音）开始播
        val startMs = if (current <= 0 && !skipEdge) 0L else (lines.getOrNull(current)?.s ?: 0L)
        posSec = startMs / 1000.0
        runCatching { c.seekTo(startMs) }
        // 点进来就是想听：直接从这一句开始
        c.play()
        FamDownloads.autoCache(ctx, act.f)
    }

    /* 角色 / 片头片尾开关同步到播放服务 */
    LaunchedEffect(role) {
        LoopBus.role = role
        LoopBus.roleHandled = -1
        LoopBus.roleListen = -1
        myTurn = -1
    }
    LaunchedEffect(skipEdge) { LoopBus.skipEdge = skipEdge }

    /* 播放器监听 + 服务事件 */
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
        LoopBus.onFamEvent = { ev, idx ->
            when (ev) {
                0 -> {                 // 逐句过关：这一句读完了一遍，已停住等用户选择（再听一遍 / 下一句）
                    waiting = true
                    playedNow = LoopBus.loopDone.coerceAtLeast(1)
                    if (idx >= 0) current = idx
                }
                1 -> finished = true  // 整幕播完
                2 -> {                // 一句完整播完 → 自动记「已听」
                    if (idx >= 0) {
                        FamProgress.markDone(ctx, ep.id, act.act, idx, lines.size)
                        doneVer++
                    }
                }
                3 -> myTurn = idx     // 角色扮演：轮到我自己读，播放器已停在这句句首
            }
        }
        LoopBus.onError = { msg -> errMsg = msg }
        onDispose {
            c.removeListener(l)
            LoopBus.onFamEvent = null
            LoopBus.onError = null
        }
    }

    /* 计时 / 当前句跟随 */
    LaunchedEffect(controller, ep.id, actIdx) {
        val c: MediaController = controller ?: return@LaunchedEffect
        while (true) {
            delay(200)
            val pos = c.currentPosition / 1000.0
            if (c.currentPosition >= 0) posSec = pos
            if (c.duration > 0) durSec = c.duration / 1000.0
            if (myTurn >= 0 && LoopBus.roleHandled != myTurn) myTurn = -1
            /* 区间循环（连播 / 整幕循环）：播过终点 B 句的句尾就回到起点 A 句 */
            if (rangeLoop && selA >= 0 && selB >= selA && (mode == FamMode.ALL || mode == FamMode.ACT) && c.isPlaying) {
                val endB = lines.getOrNull(selB)?.e ?: Long.MAX_VALUE
                if (c.currentPosition > endB + 60 && selA in lines.indices) {
                    // 回到 A 句开头接着播（不重建播放器）
                    val a = selA
                    current = a
                    LoopBus.anchor = a
                    LoopBus.loopDone = 0
                    LoopBus.holdUntil = 0
                    waiting = false
                    lineSpeed = 0f
                    playedNow = 0
                    runCatching { c.playbackParameters = PlaybackParameters(speed) }
                    runCatching { c.seekTo(lines[a].s) }
                    if (!c.playWhenReady) c.play()
                }
            }
            if (c.isPlaying) {
                val i = if (mode == FamMode.ALL || mode == FamMode.ACT) {
                    lines.indexOfLast { it.s <= (pos * 1000).toLong() + 60 }
                        .coerceIn(0, max(0, lines.lastIndex))
                } else {
                    LoopBus.anchor.coerceIn(0, max(0, lines.lastIndex))
                }
                if (i != current) current = i
            }
        }
    }

    /* 当前句变了：存进度；用户没在滑时跟到可见区 */
    LaunchedEffect(current) {
        if (lines.isEmpty()) return@LaunchedEffect
        FamProgress.setPos(ctx, ep.id, act.act, current)
        FamProgress.setLast(ctx, ep.id, actIdx, current)
        if (!listState.isScrollInProgress) {
            runCatching { listState.animateScrollToItem(max(0, current - 1)) }
        }
    }

    fun jumpTo(i: Int, play: Boolean = true) {
        if (lines.isEmpty()) return
        val idx = i.coerceIn(0, lines.lastIndex)
        if (rangeLoop && selB >= selA && selA >= 0 && (idx < selA || idx > selB)) rangeLoop = false
        current = idx
        LoopBus.anchor = idx
        LoopBus.loopDone = 0
        LoopBus.holdUntil = 0
        LoopBus.roleHandled = -1
        LoopBus.roleListen = -1
        myTurn = -1
        waiting = false
        finished = false
        lineSpeed = 0f
        playedNow = 0
        controller?.playbackParameters = PlaybackParameters(speed)
        controller?.seekTo(lines[idx].s)
        if (play) controller?.play()
    }

    /* 复读区间：长按句子——第一下设起点 A，再长按一句设终点 B（B 在 A 前面会自动交换）；再长按从头重选 */
    fun markBoundary(i: Int) {
        if (i !in lines.indices) return
        if (selA < 0 || selB >= 0) {
            selA = i; selB = -1; rangeLoop = false
            Toast.makeText(ctx, "已设起点：第 ${i + 1} 句，再长按一句设为终点", Toast.LENGTH_SHORT).show()
        } else if (i == selA) {
            selA = -1; selB = -1; rangeLoop = false
            Toast.makeText(ctx, "已取消复读区间", Toast.LENGTH_SHORT).show()
        } else {
            val a = minOf(selA, i); val b = maxOf(selA, i)
            selA = a; selB = b
            Toast.makeText(ctx, "复读区间：第 ${a + 1}–${b + 1} 句（共 ${b - a + 1} 句）", Toast.LENGTH_SHORT).show()
        }
    }

    /* 区间内循环：从 A 句开始，听完 B 句回到 A 句 */
    fun startRangeLoop() {
        if (selA < 0 || selB < selA) return
        rangeLoop = true
        jumpTo(selA)
    }

    /* 跳过本区间：直接去 B 句的下一句 */
    fun skipRange() {
        rangeLoop = false
        val to = if (selB >= 0) selB + 1 else current + 1
        if (to <= lines.lastIndex) jumpTo(to)
        else if (actIdx + 1 < ep.acts.size) onSwitchAct(actIdx + 1)
        else {
            finished = true
            controller?.pause()
        }
    }

    fun clearRange() {
        selA = -1; selB = -1; rangeLoop = false
    }

    fun applyMode(m: FamMode) {
        mode = m
        setPrefs.edit().putString("fam_mode", m.name).apply()
        LoopBus.mode = m.code
        LoopBus.anchor = current
        LoopBus.loopDone = 0
        LoopBus.holdUntil = 0
        LoopBus.roleHandled = -1
        LoopBus.roleListen = -1
        myTurn = -1
        waiting = false
        finished = false
        lineSpeed = 0f
        playedNow = 0
        // 角色扮演只在连播 / 整幕循环下有意义
        if (m == FamMode.LOOP || m == FamMode.STEP) role = ""
        val c = controller ?: return
        c.playbackParameters = PlaybackParameters(speed)
        c.seekTo(lines.getOrNull(current)?.s ?: 0L)
        c.play()
    }

    /* 角色扮演：点「听原音」放行这一句；点「读完了」或倒计时结束进入下一句 */
    fun roleListenNow(i: Int) {
        if (i !in lines.indices) return
        LoopBus.roleListen = i
        LoopBus.roleHandled = i
        myTurn = -1
        controller?.seekTo(lines[i].s)
        controller?.play()
    }

    fun roleDone(i: Int) {
        myTurn = -1
        LoopBus.roleHandled = -1
        LoopBus.roleListen = -1
        val at = if (i in lines.indices) i else current
        if (at < lines.lastIndex) jumpTo(at + 1)
        else if (actIdx + 1 < ep.acts.size) onSwitchAct(actIdx + 1)
        else {
            finished = true
            controller?.pause()
        }
    }

    /* 选角色：如果当前是单句循环/逐句过关，自动切到整幕循环（角色扮演靠连播推进） */
    fun chooseRole(name: String) {
        if (name.isNotEmpty() && mode != FamMode.ALL && mode != FamMode.ACT) applyMode(FamMode.ACT)
        role = if (role == name) "" else name
        LoopBus.roleHandled = -1
        LoopBus.roleListen = -1
        myTurn = -1
        // 停在原句重新走一遍角色判定（取消角色时直接接着播）
        val c = controller ?: return
        if (!c.isPlaying) {
            c.seekTo(lines.getOrNull(current)?.s ?: 0L)
            c.play()
        }
    }

    /* 逐句过关：从本句句首再播一遍（播完一遍又会停住；遍数继续累计，临时语速保留） */
    fun replayLine() {
        waiting = false
        LoopBus.holdUntil = 0
        controller?.playbackParameters = PlaybackParameters(if (lineSpeed > 0f) lineSpeed else speed)
        controller?.seekTo(lines.getOrNull(current)?.s ?: 0L)
        controller?.play()
    }

    /* 逐句过关：设置本句临时语速（只对这一句生效，换到下一句恢复全局语速） */
    fun setLineSpeed(v: Float) {
        lineSpeed = if (v == speed) 0f else v
        controller?.playbackParameters = PlaybackParameters(if (lineSpeed > 0f) lineSpeed else speed)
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
        if (myTurn >= 0 && myTurn == current) {   // 轮到我读时按播放 = 听原音
            roleListenNow(myTurn)
            return
        }
        if (waiting) {                            // 逐句过关停在句尾时按播放 = 再听一遍本句
            replayLine()
            return
        }
        LoopBus.anchor = current
        LoopBus.loopDone = 0
        LoopBus.holdUntil = 0
        waiting = false
        c.play()
    }

    fun goNext() {
        if (rangeLoop && selA >= 0 && selB >= selA) {
            // 区间循环：在 B 句（或已经跑到区间外）就回到 A 句重新来；否则正常下一句
            if (current >= selB || current < selA) { jumpTo(selA); return }
        }
        if (current < lines.lastIndex) {
            jumpTo(current + 1)
        } else if (actIdx + 1 < ep.acts.size) {
            onSwitchAct(actIdx + 1)
        } else {
            finished = true
            controller?.pause()
        }
    }

    /* 角色扮演：轮到我读时按句子时长留出跟读时间（句长 + 2 秒），读完可点「读完了」提前继续 */
    LaunchedEffect(myTurn) {
        val t = myTurn
        if (t < 0 || t !in lines.indices) return@LaunchedEffect
        val sec = (lines[t].e - lines[t].s) / 1000.0
        myLeft = kotlin.math.ceil(sec).toInt() + 2
        while (myLeft > 0) {
            delay(1000)
            if (myTurn != t) return@LaunchedEffect
            myLeft--
        }
        if (myTurn == t) roleDone(t)
    }

    /* 单句卡片视图与播放位置双向同步 */
    LaunchedEffect(current, view) {
        if (view != FamView.CARD) return@LaunchedEffect
        if (!pagerState.isScrollInProgress && pagerState.currentPage != current) {
            runCatching { pagerState.animateScrollToPage(current) }
        }
    }
    LaunchedEffect(pagerState.settledPage, view) {
        if (view != FamView.CARD) return@LaunchedEffect
        if (pagerState.settledPage != current) jumpTo(pagerState.settledPage)
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().background(Bg)) {

            /* ---------- 顶栏 ---------- */
            Row(
                Modifier.fillMaxWidth().padding(start = 4.dp, end = 10.dp, top = 6.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier.size(40.dp).clip(CircleShape).clickable {
                        controller?.pause()
                        LoopBus.mode = LoopBus.OFF
                        onBack()
                    },
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = Ink) }

                Column(
                    Modifier.weight(1f).clickable {
                        // 点标题切幕：I → II → III
                        if (ep.acts.size > 1) onSwitchAct((actIdx + 1) % ep.acts.size)
                    }
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "EP ${p2(ep.id)} · Act ${FamRepo.roman(act.act)}",
                            fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Accent
                        )
                        if (ep.acts.size > 1) {
                            Text("切幕 ⇄", fontSize = 10.sp, color = Dim2,
                                modifier = Modifier.padding(start = 6.dp))
                        }
                    }
                    Text(
                        ep.en, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = Ink,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 1.dp)
                    )
                }

                // 视图切换：歌词列表 ⇄ 单句卡片
                Text(
                    if (view == FamView.LYRICS) "单句" else "歌词",
                    fontSize = 11.sp, color = Body,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(Bg3)
                        .clickable {
                            view = if (view == FamView.LYRICS) FamView.CARD else FamView.LYRICS
                            setPrefs.edit().putString("fam_view", view.name).apply()
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                )
                Spacer(Modifier.width(6.dp))

                // 字幕档位：右上角一枚，点一下切换
                Text(
                    sub.label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Accent,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(AccentSoft)
                        .clickable {
                            sub = FamSub.entries[(sub.ordinal + 1) % FamSub.entries.size]
                            setPrefs.edit().putString("fam_sub", sub.name).apply()
                            revealed.clear(); revealZh.clear()
                        }
                        .padding(horizontal = 11.dp, vertical = 6.dp)
                )
            }

            /* ---------- 进度概览 ---------- */
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("第 ${current + 1} / ${lines.size} 句",
                    fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = Body)
                Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f).height(3.dp).clip(RoundedCornerShape(50)).background(Line)) {
                    Box(
                        Modifier.fillMaxWidth(
                            if (lines.isNotEmpty()) (current + 1).toFloat() / lines.size else 0f
                        ).height(3.dp).clip(RoundedCornerShape(50))
                            .background(Accent.copy(alpha = 0.55f))
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text("已听 $doneCount", fontSize = 11.sp, color = Accent2)
                Spacer(Modifier.width(6.dp))
                Text(
                    "跳过片头",
                    fontSize = 10.sp, maxLines = 1,
                    fontWeight = if (skipEdge) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (skipEdge) Accent else Dim2,
                    modifier = Modifier.clip(RoundedCornerShape(50))
                        .background(if (skipEdge) AccentSoft else Bg3)
                        .clickable {
                            skipEdge = !skipEdge
                            setPrefs.edit().putBoolean("fam_skip_edge", skipEdge).apply()
                        }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }

            /* ---------- 播放失败 ---------- */
            errMsg?.let { msg ->
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp)
                        .clip(RoundedCornerShape(10.dp)).background(Color(0xFFFFF1F0))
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

            /* ---------- 句子列表 / 单句卡片 ---------- */
            if (view == FamView.LYRICS) {
                /* ---------- 句子列表 ---------- */
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 10.dp),
                    contentPadding = PaddingValues(vertical = 4.dp)
                ) {
                    itemsIndexed(lines) { i, line ->
                        val active = i == current
                        val showEn = sub != FamSub.BLIND || revealed[i] == true
                        val showZh = when (sub) {
                            FamSub.BOTH -> true
                            FamSub.EN -> revealZh[i] == true
                            FamSub.BLIND -> revealed[i] == true && line.zh.isNotEmpty()
                        }
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 3.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (active) Bg2 else Color.Transparent)
                                .border(
                                    if (active) 1.5.dp else 0.dp,
                                    if (active) Accent.copy(alpha = 0.45f) else Color.Transparent,
                                    RoundedCornerShape(14.dp)
                                )
                                .combinedClickable(
                                    onClick = { jumpTo(i) },
                                    onLongClick = { markBoundary(i) }
                                )
                                .padding(horizontal = 10.dp, vertical = 10.dp)
                        ) {
                            // 左边：句序
                            Column(
                                Modifier.width(26.dp).padding(top = 3.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                val sn = if (i + 1 < 10) "0${i + 1}" else "${i + 1}"
                                Text(
                                    sn, fontSize = 9.5.sp,
                                    color = if (active) Accent else Dim2,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                            Spacer(Modifier.width(6.dp))

                            Column(Modifier.weight(1f)) {
                                if (showEn) {
                                    ClickableText(
                                        text = AnnotatedString(line.en),
                                        style = TextStyle(
                                            fontSize = 15.5.sp,
                                            lineHeight = 23.sp,
                                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (active) Ink else Body
                                        ),
                                        onClick = { off -> wordAt(line.en, off)?.let { w -> popupWord = w } }
                                    )
                                } else {
                                    Box(
                                        Modifier.clip(RoundedCornerShape(6.dp))
                                            .clickable { revealed[i] = true }
                                            .then(
                                                if (Build.VERSION.SDK_INT >= 31) Modifier.blur(12.dp)
                                                else Modifier.alpha(0.10f)
                                            )
                                    ) {
                                        Text(
                                            line.en, fontSize = 15.5.sp, lineHeight = 23.sp,
                                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (active) Ink else Body
                                        )
                                    }
                                                                   if (active) {
                                        Text(
                                            "点击偷看字幕", fontSize = 9.5.sp, color = Dim2,
                                            modifier = Modifier.padding(top = 3.dp)
                                        )
                                    }
                                }
                                if (line.zh.isNotEmpty()) {
                                    if (showZh) {
                                        Text(
                                            line.zh, fontSize = 12.5.sp,
                                            color = if (active) Accent else Dim, lineHeight = 18.sp,
                                            modifier = Modifier.padding(top = 4.dp)
                                        )
                                    } else if (sub == FamSub.EN) {
                                        Icon(
                                            Icons.Filled.Translate, "显示翻译", tint = Dim2,
                                            modifier = Modifier.padding(top = 4.dp)
                                                .clip(RoundedCornerShape(9.dp)).background(Bg3)
                                                .clickable { revealZh[i] = true }
                                                .padding(5.dp)
                                                .size(13.dp)
                                        )
                                    }
                                }
                            }


                        }
                    }
                    item { Spacer(Modifier.height(6.dp)) }
                }
            } else {
                /* 单句卡片：一句一屏，播完自动滑到下一句，也能左右滑自己找 */
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 26.dp, vertical = 6.dp),
                    pageSpacing = 14.dp
                ) { page ->
                    val line = lines[page]
                    val showEn = sub != FamSub.BLIND || revealed[page] == true
                    val showZh = when (sub) {
                        FamSub.BOTH -> true
                        FamSub.EN -> revealZh[page] == true
                        FamSub.BLIND -> revealed[page] == true && line.zh.isNotEmpty()
                    }
                    Column(
                        Modifier.fillMaxSize()
                            .clip(RoundedCornerShape(20.dp))
                            .background(Bg2)
                            .border(
                                1.5.dp,
                                if (page == current) Accent.copy(alpha = 0.45f) else Line,
                                RoundedCornerShape(20.dp)
                            )
                            // 盲听时整张卡点一下就能偷看字幕，不用对准文字；长按设复读区间
                            .combinedClickable(
                                onClick = { if (!showEn) revealed[page] = true },
                                onLongClick = { markBoundary(page) }
                            )
                            .padding(horizontal = 18.dp, vertical = 18.dp)
                    ) {
                        Text("第 ${page + 1} / ${lines.size} 句", fontSize = 11.sp, color = Dim2)
                        Spacer(Modifier.weight(1f))
                        if (showEn) {
                            ClickableText(
                                text = AnnotatedString(line.en),
                                style = TextStyle(
                                    fontSize = 19.sp, lineHeight = 30.sp,
                                    fontWeight = FontWeight.Medium, color = Ink
                                ),
                                onClick = { off -> wordAt(line.en, off)?.let { w -> popupWord = w } }
                            )
                        } else {
                            Box(
                                Modifier.clip(RoundedCornerShape(8.dp))
                                    .clickable { revealed[page] = true }
                                    .then(
                                        if (Build.VERSION.SDK_INT >= 31) Modifier.blur(14.dp)
                                        else Modifier.alpha(0.10f)
                                    )
                            ) {
                                Text(
                                    line.en, fontSize = 19.sp, lineHeight = 30.sp,
                                    fontWeight = FontWeight.Medium, color = Ink
                                )
                            }
                            Text(
                                "点击偷看字幕", fontSize = 11.sp, color = Dim2,
                                modifier = Modifier.padding(top = 8.dp)
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        if (line.zh.isNotEmpty()) {
                            if (showZh) {
                                Text(line.zh, fontSize = 13.sp, color = Dim, lineHeight = 20.sp)
                            } else if (sub == FamSub.EN) {
                                Icon(
                                    Icons.Filled.Translate, "显示翻译", tint = Dim2,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(Bg3)
                                        .clickable { revealZh[page] = true }
                                        .padding(6.dp)
                                        .size(18.dp)
                                )
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        Text("左右滑动切换句子", fontSize = 10.sp, color = Dim2)
                    }
                }
            }

            /* ---------- 底部控制 ---------- */
            Surface(color = Bg2, shadowElevation = 10.dp) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {

                    /* 复读区间条：长按句子选 A→B，然后循环本区间或跳过它 */
                    if (selA >= 0) {
                        val ready = selB >= selA
                        Row(
                            Modifier.fillMaxWidth().padding(top = 8.dp)
                                .clip(RoundedCornerShape(12.dp)).background(Accent2Soft)
                                .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    if (ready) "复读区间 · 第 ${selA + 1}–${selB + 1} 句（${selB - selA + 1} 句）"
                                    else "复读区间 · 已选起点 第 ${selA + 1} 句",
                                    fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = Ink,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    when {
                                        !ready -> "长按另一句设为终点（长按起点可取消）"
                                        rangeLoop -> "区间循环中 · 听完第 ${selB + 1} 句回到第 ${selA + 1} 句"
                                        else -> "长按句子可重选区间"
                                    },
                                    fontSize = 9.5.sp, color = Dim, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 2.dp)
                                )
                            }
                            if (ready) {
                                Text(
                                    if (rangeLoop) "循环中 ✓" else "↻ 循环区间",
                                    fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                                    color = if (rangeLoop) Color.White else Accent2,
                                    modifier = Modifier.clip(RoundedCornerShape(9.dp))
                                        .background(if (rangeLoop) Accent2 else Bg2)
                                        .clickable { if (rangeLoop) rangeLoop = false else startRangeLoop() }
                                        .padding(horizontal = 9.dp, vertical = 6.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "跳过 →",
                                    fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Body,
                                    modifier = Modifier.clip(RoundedCornerShape(9.dp)).background(Bg2)
                                        .clickable { skipRange() }
                                        .padding(horizontal = 9.dp, vertical = 6.dp)
                                )
                            }
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "✕", fontSize = 12.sp, color = Dim,
                                modifier = Modifier.clip(RoundedCornerShape(50))
                                    .clickable { clearRange() }
                                    .padding(horizontal = 7.dp, vertical = 6.dp)
                            )
                        }
                    }

                    if (myTurn >= 0) {
                        val letter = roles.indexOf(role).let { if (it >= 0) ('A' + it) else 'A' }
                        Row(
                            Modifier.fillMaxWidth().padding(top = 6.dp)
                                .clip(RoundedCornerShape(12.dp)).background(AccentSoft)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "轮到你读 · $letter · $role",
                                    fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = Ink,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    if (myLeft > 0) "留出 $myLeft 秒给你读 · 读完点「读完了」"
                                    else "读完了就点下一步",
                                    fontSize = 10.sp, color = Dim,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 2.dp)
                                )
                            }
                            PillBtn("🔊 听原音", primary = false) { roleListenNow(myTurn) }
                            Spacer(Modifier.width(6.dp))
                            PillBtn("读完了 →", primary = true) { roleDone(myTurn) }
                        }
                    }
                    if (mode == FamMode.STEP && !finished) {
                        val effSpeed = if (lineSpeed > 0f) lineSpeed else speed
                        val playingLine = isPlaying
                        Column(
                            Modifier.fillMaxWidth().padding(top = 8.dp)
                                .clip(RoundedCornerShape(14.dp)).background(AccentSoft)
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            /* 标题行：图标 + 状态 + 已听遍数 */
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    Modifier.size(22.dp).clip(CircleShape).background(Accent),
                                    contentAlignment = Alignment.Center
                                ) { Text("🎧", fontSize = 11.sp) }
                                Spacer(Modifier.width(8.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        when {
                                            playingLine -> "正在播放本句…"
                                            waiting -> "本句已听完"
                                            else -> "已暂停"
                                        },
                                        fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = Ink
                                    )
                                    Text(
                                        when {
                                            playingLine && effSpeed < 1f -> "正在用 ${spd(effSpeed)} 慢速播放，播完自动停住"
                                            playingLine -> "播完会自动停住，再决定重听还是下一句"
                                            waiting && effSpeed < 1f -> "已放慢到 ${spd(effSpeed)}，再听一遍会更容易听懂"
                                            waiting -> "没听清就降点语速再听一遍，听懂了直接去下一句"
                                            else -> "点「重新听本句」从头再听，或直接去下一句"
                                        },
                                        fontSize = 10.sp, color = Dim, lineHeight = 14.sp,
                                        modifier = Modifier.padding(top = 2.dp)
                                    )
                                }
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    when {
                                        playedNow > 0 -> "已听 $playedNow 遍"
                                        playingLine -> "播放中"
                                        else -> "第 1 遍"
                                    },
                                    fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = Accent,
                                    modifier = Modifier.clip(RoundedCornerShape(50)).background(Bg2)
                                        .padding(horizontal = 7.dp, vertical = 3.dp)
                                )
                            }

                            /* 本句语速：只对这一句临时生效，换句恢复全局语速 */
                            Row(
                                Modifier.fillMaxWidth().padding(top = 9.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("本句语速", fontSize = 10.5.sp, color = Dim)
                                Spacer(Modifier.width(6.dp))
                                Row(
                                    Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    FAM_SPEEDS.forEach { v ->
                                        val on = effSpeed == v
                                        Text(
                                            spd(v), fontSize = 11.sp, maxLines = 1,
                                            fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                                            color = if (on) Color.White else Body,
                                            modifier = Modifier.clip(RoundedCornerShape(8.dp))
                                                .background(if (on) Accent else Bg2)
                                                .border(1.dp, if (on) Accent else Line, RoundedCornerShape(8.dp))
                                                .clickable { setLineSpeed(v) }
                                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }
                            if (lineSpeed > 0f) {
                                Text(
                                    "只对本句生效，进入下一句自动恢复 ${spd(speed)}",
                                    fontSize = 9.5.sp, color = Accent,
                                    modifier = Modifier.padding(top = 5.dp)
                                )
                            }

                            /* 两个动作：再听一遍（保留当前语速） / 听懂了去下一句（恢复全局语速） */
                            Row(
                                Modifier.fillMaxWidth().padding(top = 9.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    if (effSpeed == 1f) "↻ 重新听本句" else "↻ 用 ${spd(effSpeed)} 重听",
                                    fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Accent,
                                    textAlign = TextAlign.Center, maxLines = 1,
                                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                                        .background(Bg2)
                                        .border(1.dp, Accent.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                                        .clickable { replayLine() }
                                        .padding(vertical = 9.dp)
                                )
                                Text(
                                    if (rangeLoop && selB >= selA && current >= selB) "↻ 回到第 ${selA + 1} 句"
                                    else "听懂了 · 下一句 →",
                                    fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.White,
                                    textAlign = TextAlign.Center, maxLines = 1,
                                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                                        .background(Accent)
                                        .clickable { goNext() }
                                        .padding(vertical = 9.dp)
                                )
                            }
                        }
                    }
                    if (finished) {
                        Row(
                            Modifier.fillMaxWidth().padding(top = 6.dp)
                                .clip(RoundedCornerShape(12.dp)).background(Accent2Soft)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("本幕播完", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = Ink,
                                modifier = Modifier.weight(1f))
                            PillBtn("再来一遍", primary = false) {
                                finished = false
                                jumpTo(0)
                            }
                            Spacer(Modifier.width(6.dp))
                            PillBtn("下一幕 →", primary = true) {
                                if (actIdx + 1 < ep.acts.size) onSwitchAct(actIdx + 1) else onBack()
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
                                val i = lines.indexOfLast { it.s <= ms + 60 }
                                    .coerceIn(0, max(0, lines.lastIndex))
                                current = i
                                LoopBus.anchor = i
                                LoopBus.loopDone = 0
                                waiting = false
                                finished = false
                                lineSpeed = 0f
                                playedNow = 0
                                if (rangeLoop && selB >= selA && selA >= 0 && (i < selA || i > selB)) rangeLoop = false
                                controller?.playbackParameters = PlaybackParameters(speed)
                            }
                        },
                        valueRange = 0f..total,
                        colors = SliderDefaults.colors(
                            thumbColor = Accent, activeTrackColor = Accent, inactiveTrackColor = Line
                        )
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(fmtTime(seekPreview?.toDouble() ?: posSec), fontSize = 10.5.sp, color = Dim)
                        Text("Act ${FamRepo.roman(act.act)} · ${fmtTime(durSec)}",
                            fontSize = 10.5.sp, color = Dim)
                    }

                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircleBtn(Icons.Filled.SkipPrevious, 44) { jumpTo(current - 1) }
                        Spacer(Modifier.width(22.dp))
                        Box(
                            Modifier.size(60.dp).clip(CircleShape).background(Accent)
                                .clickable { togglePlay() },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = "播放", tint = Color.White,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                        Spacer(Modifier.width(22.dp))
                        CircleBtn(Icons.Filled.SkipNext, 44) { goNext() }
                    }

                    Row(
                        Modifier.fillMaxWidth().padding(bottom = if (roles.isEmpty()) 8.dp else 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FamMode.entries.forEach { m ->
                                val on = m == mode
                                Text(
                                    m.label, fontSize = 11.5.sp, maxLines = 1,
                                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (on) Color.White else Body,
                                    modifier = Modifier.clip(RoundedCornerShape(9.dp))
                                        .background(if (on) Accent else Bg3)
                                        .clickable { applyMode(m) }
                                        .padding(horizontal = 10.dp, vertical = 7.dp)
                                )
                            }
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(
                            spd(speed), fontSize = 11.5.sp, color = Ink, fontWeight = FontWeight.Medium,
                            modifier = Modifier.clip(RoundedCornerShape(9.dp)).background(Bg3)
                                .clickable {
                                    val i = (FAM_SPEEDS.indexOf(speed) + 1) % FAM_SPEEDS.size
                                    speed = FAM_SPEEDS[i]
                                    lineSpeed = 0f
                                    controller?.playbackParameters = PlaybackParameters(speed)
                                    setPrefs.edit().putFloat("fam_speed", speed).apply()
                                }
                                .padding(horizontal = 9.dp, vertical = 7.dp)
                        )
                    }

                    /* 角色扮演：选一个角色当「我」，我的台词不自动播，留时间自己读；其余角色系统自动播 */
                    if (roles.isNotEmpty()) {
                        Row(
                            Modifier.fillMaxWidth().padding(bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("我来读", fontSize = 11.sp, color = Dim2)
                            Spacer(Modifier.width(8.dp))
                            Row(
                                Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                roles.forEachIndexed { idx, name ->
                                    val on = role == name
                                    Text(
                                        "${'A' + idx} · $name",
                                        fontSize = 11.sp, maxLines = 1,
                                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (on) Accent else Body,
                                        modifier = Modifier.clip(RoundedCornerShape(9.dp))
                                            .background(if (on) AccentSoft else Bg3)
                                            .border(
                                                1.dp,
                                                if (on) Accent.copy(alpha = 0.4f) else Color.Transparent,
                                                RoundedCornerShape(9.dp)
                                            )
                                            .clickable { chooseRole(name) }
                                            .padding(horizontal = 9.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        popupWord?.let { w -> FamWordPopup(raw = w, speaker = speaker, onClose = { popupWord = null }) }
    }
}

/* ---------------- 小控件 ---------------- */

@Composable
private fun CircleBtn(icon: androidx.compose.ui.graphics.vector.ImageVector, size: Int, onClick: () -> Unit) {
    Box(
        Modifier.size(size.dp).clip(CircleShape).background(Bg3).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Icon(icon, contentDescription = null, tint = Body, modifier = Modifier.size(22.dp)) }
}

@Composable
private fun PillBtn(text: String, primary: Boolean = false, onClick: () -> Unit) {
    Text(
        text, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold,
        color = if (primary) Color.White else Accent,
        modifier = Modifier.clip(RoundedCornerShape(9.dp))
            .background(if (primary) Accent else Bg2)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    )
}

private fun p2(n: Int) = if (n < 10) "0$n" else "$n"

private fun spd(s: Float) = if (s % 1f == 0f) "${s.toInt()}×" else "${s}×"

/* ---------------- 句子点词 ---------------- */

private val WORD_RE = Regex("[A-Za-z][A-Za-z'\\u2019\\-]*")

private fun wordAt(text: String, offset: Int): String? {
    for (m in WORD_RE.findAll(text)) {
        if (offset in m.range) return m.value.trim('\'', '\u2019', '-').ifEmpty { null }
    }
    return null
}

/* ---------------- 查词弹层 ---------------- */

private sealed interface FamPopState {
    object Loading : FamPopState
    data class Ok(val r: LookupResult, val from: String) : FamPopState
    data class Err(val msg: String) : FamPopState
}

@Composable
private fun FamWordPopup(raw: String, speaker: Speaker, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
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
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { onClose() },
        contentAlignment = Alignment.BottomCenter
    ) {
        SelectionContainer {
            Column(
                Modifier.fillMaxWidth().padding(10.dp)
                    .clip(RoundedCornerShape(20.dp)).background(Bg2)
                    .border(1.dp, Line, RoundedCornerShape(20.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {}
                    .padding(horizontal = 18.dp, vertical = 15.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(word, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Ink)
                    Spacer(Modifier.width(10.dp))
                    Surface(
                        shape = RoundedCornerShape(8.dp), color = AccentSoft,
                        modifier = Modifier.clickable { speaker.word(word) }
                    ) {
                        Text("🔊", fontSize = 14.sp, modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    Surface(
                        shape = RoundedCornerShape(8.dp), color = Bg3,
                        modifier = Modifier.clickable {
                            clipboard.setText(AnnotatedString(word))
                            Toast.makeText(ctx, "已复制：$word", Toast.LENGTH_SHORT).show()
                        }
                    ) {
                        Text("复制", fontSize = 12.sp, color = Body, fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp))
                    }
                    Spacer(Modifier.weight(1f))
                    Text("关闭", fontSize = 12.sp, color = Dim2, modifier = Modifier.clickable { onClose() })
                }
                when (val s = state) {
                    FamPopState.Loading -> Text(
                        "查询中…", fontSize = 12.5.sp, color = Accent,
                        modifier = Modifier.padding(top = 12.dp)
                    )
                    is FamPopState.Err -> Text(
                        s.msg, fontSize = 12.5.sp, color = Danger, lineHeight = 18.sp,
                        modifier = Modifier.padding(top = 12.dp)
                    )
                    is FamPopState.Ok -> {
                        val r = s.r
                        if (r.ipa.isNotBlank()) Text(
                            r.ipa, fontSize = 13.sp, color = Accent2,
                            modifier = Modifier.padding(top = 5.dp)
                        )
                        if (r.meanings.isEmpty() && r.translation.isBlank()) {
                            Text("没查到释义", fontSize = 12.5.sp, color = Dim,
                                modifier = Modifier.padding(top = 9.dp))
                        }
                        r.meanings.forEach { (p, m) ->
                            Row(Modifier.padding(top = 7.dp)) {
                                if (p.isNotBlank()) Text("$p ", fontSize = 13.sp, color = Warn,
                                    fontWeight = FontWeight.SemiBold)
                                Text(m, fontSize = 13.5.sp, color = Body, lineHeight = 20.sp)
                            }
                        }
                        if (r.translation.isNotBlank() && r.meanings.isEmpty()) {
                            Text(r.translation, fontSize = 14.sp, color = Body,
                                modifier = Modifier.padding(top = 8.dp))
                        }
                        Text("来源：${s.from}", fontSize = 10.5.sp, color = Dim2,
                            modifier = Modifier.padding(top = 8.dp))
                    }
                }
            }
        }
    }
}
