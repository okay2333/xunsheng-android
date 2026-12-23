package com.xunsheng.ce.ui

import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xunsheng.ce.data.GuideRepository
import com.xunsheng.ce.data.GuideRepository.Block
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 导读页的「离开再回来」现场：是否开着、停在哪课/哪个板块、滚到第几项 */
object GuideUiState {
    var open: Boolean = false
    var lessonId: Int = 1
    var secIdx: Int = 0
    var firstIndex: Int = 0
    var firstOffset: Int = 0

    /** 从「听课」页点「导读」进入：开在当前课，从头看 */
    fun enter(lesson: Int) {
        open = true
        lessonId = lesson.coerceIn(1, GuideRepository.TOTAL)
        secIdx = 0
        firstIndex = 0
        firstOffset = 0
    }
}

/**
 * 「自学导读」阅读页：从「听课」页课头右侧的「导读」进入，默认打开当前课。
 * 顶部：返回 + 标题 + 字号 A-/A+
 * 正文：课头卡（可翻上一课/下一课）→ 板块胶囊标签（只显示该课实际存在的板块）→ 块列表（h/p/ex/tbl）
 * 阅读现场（课 / 板块 / 滚动位置）记在 GuideUiState：切到别的 tab 或别处再回来，原样接着看。
 */
@Composable
fun GuideScreen(initialLesson: Int, prefs: SharedPreferences, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var lessonId by remember {
        mutableIntStateOf(
            if (GuideUiState.open) GuideUiState.lessonId
            else initialLesson.coerceIn(1, GuideRepository.TOTAL)
        )
    }
    // 首次打开时内存里还没有缓存 → 异步读；之后重建（切 tab 回来）直接同步取，首帧就能恢复滚动位置
    var lesson by remember { mutableStateOf<GuideRepository.Lesson?>(GuideRepository.peek(ctx, lessonId)) }
    var loaded by remember { mutableStateOf(lesson != null) }
    var secIdx by remember(lessonId) {
        mutableIntStateOf(if (lessonId == GuideUiState.lessonId) GuideUiState.secIdx else 0)
    }
    var fs by remember { mutableIntStateOf(prefs.getInt("guide_fs", 1).coerceIn(0, 2)) }
    val s = when (fs) { 0 -> 0.92f; 2 -> 1.10f; else -> 1f }
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = if (GuideUiState.open) GuideUiState.firstIndex else 0,
        initialFirstVisibleItemScrollOffset = if (GuideUiState.open) GuideUiState.firstOffset else 0
    )

    // 滚动位置实时写回：离开页面（切 tab / 切课）后回来还能停在原处
    LaunchedEffect(listState) {
        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
            .collect { (i, o) ->
                GuideUiState.firstIndex = i
                GuideUiState.firstOffset = o
            }
    }
    LaunchedEffect(lessonId, secIdx) {
        GuideUiState.lessonId = lessonId
        GuideUiState.secIdx = secIdx
    }

    fun gotoLesson(id: Int) {
        if (id !in 1..GuideRepository.TOTAL || id == lessonId) return
        GuideUiState.lessonId = id
        GuideUiState.secIdx = 0
        GuideUiState.firstIndex = 0
        GuideUiState.firstOffset = 0
        lessonId = id
        scope.launch { listState.scrollToItem(0) }
    }
    fun gotoSection(i: Int) {
        if (i == secIdx) return
        GuideUiState.secIdx = i
        GuideUiState.firstIndex = 0
        GuideUiState.firstOffset = 0
        secIdx = i
        scope.launch { listState.scrollToItem(0) }
    }

    LaunchedEffect(lessonId) {
        val cached = GuideRepository.peek(ctx, lessonId)
        if (cached != null) {
            lesson = cached
            loaded = true
        } else {
            lesson = withContext(Dispatchers.IO) { GuideRepository.lesson(ctx, lessonId) }
            loaded = true
        }
    }

    Column(Modifier.fillMaxSize().background(Bg)) {
        /* ---------- 顶栏 ---------- */
        Row(
            Modifier.fillMaxWidth().padding(start = 6.dp, end = 12.dp, top = 10.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(38.dp).clip(CircleShape).clickable { onBack() },
                contentAlignment = Alignment.Center
            ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = Ink) }
            Column(Modifier.weight(1f).padding(start = 2.dp)) {
                Text("自学导读", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Ink)
                Text("新概念英语 · 第二册", fontSize = 11.sp, color = Dim)
            }
            // 字号
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FontBtn("A-", enabled = fs > 0) {
                    fs = (fs - 1).coerceAtLeast(0); prefs.edit().putInt("guide_fs", fs).apply()
                }
                FontBtn("A+", enabled = fs < 2) {
                    fs = (fs + 1).coerceAtMost(2); prefs.edit().putInt("guide_fs", fs).apply()
                }
            }
        }

        val l = lesson
        if (l == null) {
            // 还没读到数据时不要先摆一个空列表（会把恢复的滚动位置冲掉）
            Box(Modifier.fillMaxSize().padding(top = 60.dp), contentAlignment = Alignment.TopCenter) {
                Text(
                    if (!loaded) "正在加载…" else "这本安装包里没有内置「自学导读」数据。",
                    fontSize = 13.sp, color = Dim, textAlign = TextAlign.Center
                )
            }
            return@Column
        }
        val sec = l.sections.getOrNull(secIdx.coerceIn(0, (l.sections.size - 1).coerceAtLeast(0)))

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 32.dp)
        ) {
            /* ---------- 课头卡 ---------- */
            item {
                Column(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp)).background(Bg2)
                        .border(1.dp, Line, RoundedCornerShape(16.dp)).padding(14.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.clip(RoundedCornerShape(8.dp)).background(AccentSoft)
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                "第 %02d 课".format(lessonId),
                                fontSize = 11.sp, color = Accent, fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        NavArrow(Icons.Filled.ChevronLeft, "上一课", lessonId > 1) { gotoLesson(lessonId - 1) }
                        Text(
                            "$lessonId / ${GuideRepository.TOTAL}",
                            fontSize = 11.sp, color = Dim2, modifier = Modifier.padding(horizontal = 4.dp)
                        )
                        NavArrow(Icons.Filled.ChevronRight, "下一课", lessonId < GuideRepository.TOTAL) {
                            gotoLesson(lessonId + 1)
                        }
                    }
                    Text(
                        l.en,
                        fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Ink,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                    if (l.zh.isNotEmpty()) {
                        Text(l.zh, fontSize = 13.sp, color = Dim, modifier = Modifier.padding(top = 2.dp))
                    }
                }
            }

            /* ---------- 板块标签 ---------- */
            item {
                Row(
                    Modifier.fillMaxWidth().padding(top = 12.dp).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    l.sections.forEachIndexed { i, item ->
                        val on = i == secIdx
                        Text(
                            item.name,
                            fontSize = 13.sp,
                            fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (on) androidx.compose.ui.graphics.Color.White else Body,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (on) Accent else Bg2)
                                .border(1.dp, if (on) Accent else Line, RoundedCornerShape(50))
                                .clickable { gotoSection(i) }
                                .padding(horizontal = 14.dp, vertical = 7.dp)
                        )
                    }
                }
            }
            /* 板块说明行 */
            if (sec != null) {
                item {
                    Text(
                        "${sec.en} · ${sec.blocks.size} 条",
                        fontSize = 11.sp, color = Dim2,
                        modifier = Modifier.padding(top = 10.dp, bottom = 2.dp)
                    )
                }
                itemsIndexed(sec.blocks) { _, b -> BlockView(b, s) }
            }
            /* 页脚 */
            item {
                Text(
                    "— 第 $lessonId 课 · ${sec?.name ?: ""} 完 —",
                    fontSize = 11.sp, color = Dim2, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 22.dp)
                )
            }
        }
    }
}

@Composable
private fun FontBtn(label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(width = 36.dp, height = 30.dp).clip(RoundedCornerShape(9.dp))
            .background(Bg2).border(1.dp, Line, RoundedCornerShape(9.dp))
            .clickable(enabled = enabled) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (enabled) Body else Dim2)
    }
}

@Composable
private fun NavArrow(icon: androidx.compose.ui.graphics.vector.ImageVector, desc: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(28.dp).clip(CircleShape).clickable(enabled = enabled) { onClick() },
        contentAlignment = Alignment.Center
    ) { Icon(icon, contentDescription = desc, tint = if (enabled) Accent else Dim2, modifier = Modifier.size(22.dp)) }
}

@Composable
private fun BlockView(b: Block, s: Float) {
    when (b.t) {
        "h" -> Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 2.dp), verticalAlignment = Alignment.Top) {
            Box(
                Modifier.padding(top = 5.dp).size(width = 3.dp, height = 15.dp)
                    .clip(RoundedCornerShape(2.dp)).background(Accent)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                b.x, fontSize = (15.5f * s).sp, lineHeight = (22f * s).sp,
                fontWeight = FontWeight.Bold, color = Ink
            )
        }
        "ex" -> Row(
            Modifier.fillMaxWidth().padding(vertical = 5.dp).height(IntrinsicSize.Min)
                .clip(RoundedCornerShape(12.dp)).background(Bg2)
                .border(1.dp, Line, RoundedCornerShape(12.dp))
        ) {
            Box(Modifier.width(3.dp).fillMaxHeight().background(Accent.copy(alpha = 0.55f)))
            Column(Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
                Text(
                    b.en, fontSize = (14.5f * s).sp, lineHeight = (21f * s).sp,
                    color = Ink, fontWeight = FontWeight.Medium
                )
                if (b.zh.isNotEmpty()) {
                    Text(
                        b.zh, fontSize = (12.5f * s).sp, lineHeight = (19f * s).sp,
                        color = Dim, modifier = Modifier.padding(top = 3.dp)
                    )
                }
            }
        }
        "tbl" -> Column(
            Modifier.fillMaxWidth().padding(vertical = 8.dp)
                .clip(RoundedCornerShape(12.dp)).background(Bg2)
                .border(1.dp, Line, RoundedCornerShape(12.dp))
        ) {
            Row(Modifier.fillMaxWidth().background(Bg3)) {
                b.head.forEach { c ->
                    Text(
                        c, Modifier.weight(1f).padding(horizontal = 4.dp, vertical = 8.dp),
                        fontSize = (12f * s).sp, fontWeight = FontWeight.Bold, color = Ink,
                        textAlign = TextAlign.Center
                    )
                }
            }
            b.rows.forEachIndexed { ri, row ->
                HorizontalDivider(thickness = 1.dp, color = Line)
                Row(Modifier.fillMaxWidth()) {
                    row.forEach { c ->
                        Text(
                            c, Modifier.weight(1f).padding(horizontal = 4.dp, vertical = 7.dp),
                            fontSize = (11.5f * s).sp, lineHeight = (16f * s).sp, color = Body,
                            textAlign = TextAlign.Center
                        )
                    }
                }
                if (ri == b.rows.lastIndex && b.cap.isNotEmpty()) {
                    HorizontalDivider(thickness = 1.dp, color = Line)
                    Text(
                        b.cap, Modifier.fillMaxWidth().background(Bg3).padding(horizontal = 10.dp, vertical = 7.dp),
                        fontSize = (11.5f * s).sp, color = Dim
                    )
                }
            }
        }
        else -> Text(
            b.x, fontSize = (14.5f * s).sp, lineHeight = (23.5f * s).sp, color = Body,
            textAlign = TextAlign.Justify,
            modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp)
        )
    }
}