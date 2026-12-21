package com.xunsheng.ce.ui

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xunsheng.ce.data.BaiduApi
import com.xunsheng.ce.data.BaiduConfig
import com.xunsheng.ce.data.DataRepository
import com.xunsheng.ce.data.LookupCache
import com.xunsheng.ce.data.LookupResult
import com.xunsheng.ce.data.Speaker
import com.xunsheng.ce.data.Word
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 中英互背三档 */
enum class StudyMode(val label: String) {
    BOTH("中英对照"), EN_ONLY("只看英"), ZH_ONLY("只看中")
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun VocabScreen() {
    val ctx = LocalContext.current
    val vocab = remember { DataRepository.vocab(ctx) }
    val flags = remember { ctx.getSharedPreferences("vocab_flags", Context.MODE_PRIVATE) }

    var query by remember { mutableStateOf("") }
    // 章节会记住：切 tab 回来、下次打开都还停在上次看的那一章
    var topicIdx by remember {
        mutableIntStateOf(flags.getInt("topic", -1).coerceIn(-1, vocab.topics.size - 1))
    }
    var mode by remember {
        mutableStateOf(
            runCatching { StudyMode.valueOf(flags.getString("mode", "BOTH")!!) }
                .getOrDefault(StudyMode.BOTH)
        )
    }
    var cardMode by remember { mutableStateOf(flags.getBoolean("card", false)) }
    var version by remember { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf(false) }

    val speaker = remember {
        Speaker(ctx.applicationContext).apply {
            uk = flags.getBoolean("accent", false)
        }
    }
    DisposableEffect(Unit) { onDispose { speaker.release() } }

    val list = remember(query, topicIdx, version) {
        val q = query.trim().lowercase()
        val source = if (topicIdx >= 0) listOf(vocab.topics[topicIdx]) else vocab.topics
        source.asSequence()
            .flatMap { it.words.asSequence() }
            .filter { w ->
                q.isEmpty() || w.w.any { it.lowercase().contains(q) } || w.zh.contains(q)
            }
            .toList()
    }

    val totalWords = remember { vocab.topics.sumOf { it.words.size } }
    val chapterLabel = if (topicIdx >= 0) {
        "${topicIdx + 1}. ${vocab.topics[topicIdx].label}（${vocab.topics[topicIdx].words.size} 词）"
    } else {
        "全部章节（$totalWords 词）"
    }

    Column(Modifier.fillMaxSize().background(Bg).padding(horizontal = 14.dp)) {

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("搜单词或中文释义…", fontSize = 13.sp, color = Dim2) },
            leadingIcon = { Icon(Icons.Filled.Search, null, tint = Dim2, modifier = Modifier.size(18.dp)) },
            singleLine = true,
            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 14.sp, color = Ink),
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Accent,
                unfocusedBorderColor = Line,
                focusedContainerColor = Bg2,
                unfocusedContainerColor = Bg2,
                cursorColor = Accent
            ),
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp)
        )

        /* ---------- 章节下拉：1 2 3 … 22 ---------- */
        Box(Modifier.fillMaxWidth()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Bg2,
                modifier = Modifier.fillMaxWidth().border(1.dp, Line, RoundedCornerShape(12.dp))
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { menu = true }
            ) {
                Row(
                    Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(chapterLabel, fontSize = 13.5.sp, color = Ink, modifier = Modifier.weight(1f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(Icons.Filled.ArrowDropDown, "选择章节", tint = Dim, modifier = Modifier.size(20.dp))
                }
            }
            DropdownMenu(
                expanded = menu,
                onDismissRequest = { menu = false },
                modifier = Modifier.width(280.dp).heightIn(max = 460.dp)
            ) {
                DropdownMenuItem(
                    text = { Text("全部章节（$totalWords 词）", fontSize = 13.sp,
                        color = if (topicIdx == -1) Accent else Body,
                        fontWeight = if (topicIdx == -1) FontWeight.SemiBold else FontWeight.Normal) },
                    onClick = {
                        topicIdx = -1
                        flags.edit().putInt("topic", -1).apply()
                        menu = false
                    }
                )
                vocab.topics.forEachIndexed { i, t ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                "${i + 1}. ${t.label}（${t.words.size} 词）",
                                fontSize = 13.sp,
                                color = if (i == topicIdx) Accent else Body,
                                fontWeight = if (i == topicIdx) FontWeight.SemiBold else FontWeight.Normal
                            )
                        },
                        onClick = {
                            topicIdx = i
                            flags.edit().putInt("topic", i).apply()   // 记住这一章
                            menu = false
                        }
                    )
                }
            }
        }

        /* ---------- 互背三档 + 卡片/列表 ---------- */
        Row(
            Modifier.fillMaxWidth().padding(top = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StudyMode.entries.forEach { m ->
                val on = m == mode
                Surface(
                    shape = RoundedCornerShape(9.dp),
                    color = if (on) AccentSoft else Bg2,
                    modifier = Modifier.border(1.dp, if (on) Accent.copy(alpha = 0.4f) else Line,
                        RoundedCornerShape(9.dp)).clickable {
                        mode = m
                        flags.edit().putString("mode", m.name).apply()
                    }
                ) {
                    Text(
                        m.label,
                        fontSize = 11.sp,
                        color = if (on) Accent else Dim,
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp)
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            Surface(
                shape = RoundedCornerShape(9.dp),
                color = if (cardMode) AccentSoft else Bg2,
                modifier = Modifier.border(1.dp, if (cardMode) Accent.copy(alpha = 0.4f) else Line,
                    RoundedCornerShape(9.dp)).clickable {
                    cardMode = !cardMode
                    flags.edit().putBoolean("card", cardMode).apply()
                }
            ) {
                Text(if (cardMode) "卡片" else "列表", fontSize = 11.sp,
                    color = if (cardMode) Accent else Dim,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
            }
        }

        /* ---------- 发音 ---------- */
        Row(
            Modifier.fillMaxWidth().padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            VoiceChip(if (speaker.uk) "英音" else "美音") {
                speaker.uk = !speaker.uk
                flags.edit().putBoolean("accent", speaker.uk).apply()
            }
            val st = speaker.status
            if (!st.isNullOrEmpty()) {
                Text(st, fontSize = 10.5.sp, color = Warn, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(horizontal = 4.dp))
            } else {
                Spacer(Modifier.weight(1f))
            }
            Text("共 ${list.size} 词", fontSize = 11.sp, color = Dim2)
        }

        if (list.isEmpty()) {
            // 词库里没有：如果填了百度翻译 key，可以直接在线查
            LookupPanel(query = query.trim(), speaker = speaker, hasQuery = query.isNotBlank())
        } else if (cardMode) {
            // 换章 / 改搜索词都要重建 pager：否则页码还停在上章的几百位，新章词少就直接越界崩
            androidx.compose.runtime.key(topicIdx, query) {
                WordPager(list = list, mode = mode, speaker = speaker, flags = flags, onChanged = { version++ })
            }
        } else {
            LazyColumn(Modifier.fillMaxSize().padding(top = 6.dp)) {
                items(list) { w ->
                    WordCard(
                        word = w,
                        mode = mode,
                        prefetch = { speaker.prefetch(it) },
                        learned = flags.getBoolean("learned_" + w.head, false),
                        star = flags.getBoolean("star_" + w.head, false),
                        onSpeakWord = { speaker.word(w.head) },
                        onSpeakSentence = { speaker.sentence(w.ex, w.si) },
                        onLearned = {
                            val now = !flags.getBoolean("learned_" + w.head, false)
                            flags.edit().putBoolean("learned_" + w.head, now).apply()
                            version++
                        },
                        onStar = {
                            val now = !flags.getBoolean("star_" + w.head, false)
                            flags.edit().putBoolean("star_" + w.head, now).apply()
                            version++
                        }
                    )
                }
                item { Spacer(Modifier.height(16.dp)) }
            }
        }
    }
}


/* ---------- 词库外的词：百度翻译在线查词 ---------- */

private sealed interface LookState {
    object Idle : LookState
    object Loading : LookState
    data class Ok(val r: LookupResult) : LookState
    data class Err(val msg: String) : LookState
}

@Composable
private fun LookupPanel(query: String, speaker: Speaker, hasQuery: Boolean) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember(query) { mutableStateOf<LookState>(LookState.Idle) }
    val fyReady = BaiduConfig.fyReady(ctx)

    Column(
        Modifier.fillMaxWidth().padding(top = 26.dp, start = 6.dp, end = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (!hasQuery) {
            Text("这章没有匹配的词", color = Dim, fontSize = 13.sp)
            return@Column
        }
        Text("词库里没有「$query」", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Body)
        Spacer(Modifier.height(10.dp))
        when (val s = state) {
            LookState.Idle -> {
                if (fyReady) {
                    Text(
                        "可以用百度翻译在线查这个词，结果缓存在本机，下次不用再查",
                        fontSize = 11.sp, color = Dim2, textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(10.dp))
                    SmallButton("🔍 百度翻译查这个词") {
                        state = LookState.Loading
                        scope.launch {
                            val r = withContext(Dispatchers.IO) {
                                runCatching {
                                    LookupCache.get(ctx, query)
                                        ?: BaiduApi.translate(ctx, query).also { LookupCache.put(ctx, it) }
                                }
                            }
                            state = r.fold({ LookState.Ok(it) }, { LookState.Err(it.message ?: "查询失败") })
                        }
                    }
                } else {
                    Text(
                        "想查词库以外的词？先到「我的」页填写百度翻译 APP ID 和密钥",
                        fontSize = 11.5.sp, color = Dim2, textAlign = TextAlign.Center
                    )
                }
            }
            LookState.Loading -> Text("查询中…", fontSize = 12.sp, color = Accent)
            is LookState.Err -> {
                Text("查询失败：${s.msg}", fontSize = 12.sp, color = Danger, textAlign = TextAlign.Center)
                Spacer(Modifier.height(8.dp))
                SmallButton("重试") { state = LookState.Idle }
            }
            is LookState.Ok -> LookupCard(s.r, speaker)
        }
    }
}

@Composable
private fun LookupCard(r: LookupResult, speaker: Speaker) {
    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Bg2)
            .border(1.dp, Line, RoundedCornerShape(14.dp))
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                r.word, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Ink,
                modifier = Modifier.clickable { speaker.word(r.word) }
            )
            Spacer(Modifier.width(10.dp))
            Text("🔊", fontSize = 15.sp, modifier = Modifier.clickable { speaker.word(r.word) })
        }
        if (r.uk.isNotEmpty() || r.us.isNotEmpty()) {
            Row(Modifier.padding(top = 4.dp)) {
                if (r.uk.isNotEmpty()) Text("英 /${r.uk}/", fontSize = 12.sp, color = Accent2)
                if (r.us.isNotEmpty()) {
                    Spacer(Modifier.width(10.dp))
                    Text("美 /${r.us}/", fontSize = 12.sp, color = Accent2)
                }
            }
        }
        if (r.meanings.isNotEmpty()) {
            r.meanings.forEach { (p, m) ->
                Row(Modifier.padding(top = 8.dp)) {
                    if (p.isNotEmpty()) Text("$p ", fontSize = 13.sp, color = Warn, fontWeight = FontWeight.SemiBold)
                    Text(m, fontSize = 13.5.sp, color = Body, lineHeight = 20.sp)
                }
            }
        } else if (r.translation.isNotEmpty()) {
            Text(r.translation, fontSize = 14.sp, color = Body, modifier = Modifier.padding(top = 8.dp))
        }
        if (r.meanings.isNotEmpty() && r.translation.isNotEmpty()) {
            Text("百度翻译：${r.translation}", fontSize = 11.5.sp, color = Dim2,
                modifier = Modifier.padding(top = 8.dp))
        }
        Text("来自百度翻译 · 已缓存在本机", fontSize = 10.5.sp, color = Dim2,
            modifier = Modifier.padding(top = 10.dp))
    }
}

@Composable
private fun VoiceChip(text: String, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(9.dp),
        color = Bg2,
        modifier = Modifier.border(1.dp, Line, RoundedCornerShape(9.dp)).clickable(onClick = onClick)
    ) {
        Text(text, fontSize = 11.sp, color = Dim,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
    }
}

/** 卡片模式：一次一张，左右滑动换词 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WordPager(
    list: List<Word>,
    mode: StudyMode,
    speaker: Speaker,
    flags: SharedPreferences,
    onChanged: () -> Unit
) {
    val state = rememberPagerState(pageCount = { list.size })
    val scope = rememberCoroutineScope()

    if (list.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("这章没有匹配的词", color = Dim, fontSize = 13.sp)
        }
        return
    }

    val i = state.currentPage.coerceIn(0, list.size - 1)
    val cur = list[i]

    Column(Modifier.fillMaxSize().padding(top = 8.dp)) {
        LinearProgressIndicator(
            progress = { (i + 1f) / list.size },
            modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
            color = Accent,
            trackColor = Line
        )
        Text(
            "${i + 1} / ${list.size}   ← 左右滑动换词 →",
            fontSize = 11.sp, color = Dim2,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 6.dp)
        )

        HorizontalPager(
            state = state,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            pageSpacing = 12.dp
        ) { page ->
            val word = list[page]
            // 卡片滑到哪，就把当前 + 下一张的例句音频在后台拉好，点「🔊 例句」不用等
            LaunchedEffect(word.si) {
                speaker.prefetch(word.si)
                list.getOrNull(page + 1)?.let { speaker.prefetch(it.si) }
            }
            var revealEn by remember(word.head, mode) { mutableStateOf(false) }
            var revealZh by remember(word.head, mode) { mutableStateOf(false) }
            val star = flags.getBoolean("star_" + word.head, false)
            val learned = flags.getBoolean("learned_" + word.head, false)

            Column(
                Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(18.dp))
                    .background(Bg2)
                    .border(1.dp, Line, RoundedCornerShape(18.dp))
                    // 整张卡片点哪都能揭开，不用非得点准那块模糊
                    .clickable {
                        if (mode != StudyMode.BOTH) {
                            revealEn = true
                            revealZh = true
                        }
                    }
                    .padding(horizontal = 18.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (star) "★ 已收藏" else "☆ 收藏",
                        fontSize = 11.5.sp,
                        color = if (star) Warn else Dim2,
                        modifier = Modifier.clickable {
                            flags.edit().putBoolean("star_" + word.head, !star).apply()
                            onChanged()
                        }
                    )
                    Spacer(Modifier.weight(1f))
                    if (word.pos.isNotEmpty()) Text(word.pos, fontSize = 11.sp, color = Warn)
                }

                Spacer(Modifier.height(18.dp))

                /* 正面：单词（只看中模式下模糊，点开才看） */
                Masked(mode == StudyMode.ZH_ONLY && !revealEn, { revealEn = true }) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            word.display,
                            fontSize = 30.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.clickable { speaker.word(word.head) }
                        )
                        if (word.ipa.isNotEmpty()) {
                            Text(word.ipa, fontSize = 14.sp, color = Accent2,
                                modifier = Modifier.padding(top = 6.dp))
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SmallButton("🔊 单词") { speaker.word(word.head) }
                    SmallButton("🔊 例句") { speaker.sentence(word.ex, word.si) }
                    if (mode != StudyMode.BOTH && !revealEn.let { it && revealZh }) {
                        SmallButton("👁 揭开") {
                            revealEn = true
                            revealZh = true
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))

                /* 反面：释义（只看英模式下模糊） */
                if (word.zh.isNotEmpty()) {
                    Masked(mode == StudyMode.EN_ONLY && !revealZh, { revealZh = true }) {
                        Text(
                            word.zh,
                            fontSize = 16.sp,
                            lineHeight = 24.sp,
                            color = Body,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                if (word.ex.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Masked(mode == StudyMode.ZH_ONLY && !revealEn, { revealEn = true }) {
                        Text(
                            word.ex,
                            fontSize = 12.5.sp,
                            lineHeight = 19.sp,
                            color = Dim,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().clickable { speaker.sentence(word.ex, word.si) }
                        )
                    }
                }

                Spacer(Modifier.weight(1f))

                val hint = when {
                    mode == StudyMode.ZH_ONLY && !revealEn -> "轻点模糊处看英文"
                    mode == StudyMode.EN_ONLY && !revealZh -> "轻点模糊处看中文"
                    else -> null
                }
                if (hint != null) {
                    Text(hint, fontSize = 11.sp, color = Dim2, modifier = Modifier.padding(bottom = 8.dp))
                }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (learned) Accent2Soft else Bg3,
                    modifier = Modifier.fillMaxWidth().clickable {
                        flags.edit().putBoolean("learned_" + word.head, !learned).apply()
                        onChanged()
                    }
                ) {
                    Text(
                        if (learned) "✓ 已学过" else "标记已学",
                        fontSize = 13.sp,
                        color = if (learned) Accent2 else Accent,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 11.dp)
                    )
                }
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            SmallButton("‹ 上一个") {
                scope.launch {
                    if (state.currentPage > 0) state.animateScrollToPage(state.currentPage - 1)
                }
            }
            Spacer(Modifier.width(10.dp))
            SmallButton("🔊 读一遍") { speaker.word(cur.head) }
            Spacer(Modifier.width(10.dp))
            SmallButton("下一个 ›") {
                scope.launch {
                    if (state.currentPage < list.size - 1) state.animateScrollToPage(state.currentPage + 1)
                }
            }
        }
    }
}

/** 需要背的那一面盖住，点一下才露出来 */
@Composable
private fun Masked(hidden: Boolean, onReveal: () -> Unit, content: @Composable () -> Unit) {
    if (!hidden) {
        content()
        return
    }
    Box(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable { onReveal() }
            .then(
                if (Build.VERSION.SDK_INT >= 31) Modifier.blur(18.dp)
                else Modifier.alpha(0.06f)
            )
    ) {
        content()
    }
}

@Composable
private fun WordCard(
    word: Word,
    mode: StudyMode,
    prefetch: (Int) -> Unit,
    learned: Boolean,
    star: Boolean,
    onSpeakWord: () -> Unit,
    onSpeakSentence: () -> Unit,
    onLearned: () -> Unit,
    onStar: () -> Unit
) {
    var revealEn by remember(word.head, mode) { mutableStateOf(false) }
    var revealZh by remember(word.head, mode) { mutableStateOf(false) }
    // 列表里滚到的词，顺手把例句预取好
    LaunchedEffect(word.si) { prefetch(word.si) }

    Column(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 9.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Bg2)
            .border(1.dp, Line, RoundedCornerShape(14.dp))
            .padding(horizontal = 13.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Masked(mode == StudyMode.ZH_ONLY && !revealEn, { revealEn = true }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        word.display,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Ink,
                        modifier = Modifier.clickable(onClick = onSpeakWord)
                    )
                    Spacer(Modifier.width(8.dp))
                    if (word.ipa.isNotEmpty()) Text(word.ipa, fontSize = 12.sp, color = Accent2)
                    Spacer(Modifier.width(6.dp))
                    if (word.pos.isNotEmpty()) Text(word.pos, fontSize = 11.sp, color = Warn)
                }
            }
            Spacer(Modifier.weight(1f))
            Text(
                if (star) "★" else "☆",
                fontSize = 17.sp,
                color = if (star) Warn else Dim2,
                modifier = Modifier.clickable(onClick = onStar).padding(start = 8.dp)
            )
        }

        if (word.zh.isNotEmpty()) {
            Masked(mode == StudyMode.EN_ONLY && !revealZh, { revealZh = true }) {
                Text(
                    word.zh,
                    fontSize = 14.sp,
                    color = Body,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
        }

        if (word.ex.isNotEmpty()) {
            Masked(mode == StudyMode.ZH_ONLY && !revealEn, { revealEn = true }) {
                Row(Modifier.padding(top = 7.dp)) {
                    Box(Modifier.width(2.dp).height(28.dp).background(Line))
                    Text(
                        word.ex,
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp,
                        color = Dim,
                        modifier = Modifier.padding(start = 8.dp).clickable(onClick = onSpeakSentence)
                    )
                }
            }
        }

        Row(
            Modifier.padding(top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SmallButton("🔊 单词") { onSpeakWord() }
            SmallButton("🔊 例句") { onSpeakSentence() }
            SmallButton(if (learned) "✓ 已学过" else "标记已学") { onLearned() }
            Spacer(Modifier.weight(1f))
            if ((mode == StudyMode.ZH_ONLY && !revealEn) || (mode == StudyMode.EN_ONLY && !revealZh)) {
                Text("轻点揭开", fontSize = 10.5.sp, color = Dim2)
            }
        }
    }
}

@Composable
private fun SmallButton(text: String, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = Bg3,
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Text(
            text,
            fontSize = 11.5.sp,
            color = Accent,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        )
    }
}
