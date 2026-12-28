package com.xunsheng.ce.ui

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xunsheng.ce.data.DataRepository
import com.xunsheng.ce.data.Ecdict
import com.xunsheng.ce.data.LookupCache
import com.xunsheng.ce.data.LookupResult
import com.xunsheng.ce.data.OnlineDict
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

    // query = 输入框里正在打的字；submitted = 按回车后真正生效的搜索词。
    // 只有提交才会滚动定位，删字/清空都不会把列表弹回最开始。
    var query by remember { mutableStateOf("") }
    var submitted by remember { mutableStateOf("") }
    val kb = LocalSoftwareKeyboardController.current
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
    // 点句中任意单词 → 悬浮查词
    var popupWord by remember { mutableStateOf<String?>(null) }

    val speaker = remember {
        com.xunsheng.ce.data.SpeakerHolder.of(ctx).apply {
            uk = flags.getBoolean("accent", false)
        }
    }
    DisposableEffect(Unit) { onDispose { speaker.release() } }

    // 搜索 = 定位，不再过滤：词表始终是当前章节（或全部章节）的完整词表
    val list = remember(topicIdx) {
        val source = if (topicIdx >= 0) listOf(vocab.topics[topicIdx]) else vocab.topics
        source.asSequence().flatMap { it.words.asSequence() }.toList()
    }
    val q = submitted.trim().lowercase()
    // 命中的第一个词（q 为空时为 -1）；把 version 放进来：标记已学/星标后重新扫一遍保持最新
    val matchIdx = remember(q, list, version) {
        if (q.isEmpty()) -1
        else list.indexOfFirst { w -> w.w.any { it.lowercase().contains(q) } || w.zh.contains(q) }
    }
    val listState = rememberLazyListState()

    // 只有「提交搜索」这一下才定位；换章节/改范围也重新定位一次
    LaunchedEffect(q, list, matchIdx, cardMode) {
        if (!cardMode && q.isNotEmpty() && matchIdx >= 0) {
            listState.scrollToItem(matchIdx)
        }
    }

    val totalWords = remember { vocab.topics.sumOf { it.words.size } }
    val chapterLabel = if (topicIdx >= 0) {
        "${topicIdx + 1}. ${vocab.topics[topicIdx].label}（${vocab.topics[topicIdx].words.size} 词）"
    } else {
        "全部章节（$totalWords 词）"
    }

    Box(Modifier.fillMaxSize().background(Bg)) {
    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("搜单词或中文释义，回车定位…", fontSize = 13.sp, color = Dim2) },
            leadingIcon = { Icon(Icons.Filled.Search, null, tint = Dim2, modifier = Modifier.size(18.dp)) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    Text(
                        "✕", fontSize = 15.sp, color = Dim2,
                        modifier = Modifier.clickable {
                            query = ""
                            kb?.hide()
                        }.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {
                submitted = query.trim()
                kb?.hide()
            }),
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
            if (q.isNotEmpty() && matchIdx >= 0) {
                Text("已定位 第 ${matchIdx + 1} / ${list.size} 词", fontSize = 11.sp, color = Accent,
                    fontWeight = FontWeight.SemiBold)
            } else if (query.isNotBlank() && query.trim() != submitted.trim()) {
                Text("回车定位", fontSize = 11.sp, color = Dim2)
            } else {
                Text("共 ${list.size} 词", fontSize = 11.sp, color = Dim2)
            }
        }

        if (cardMode) {
            if (q.isNotEmpty() && matchIdx < 0) {
                // 卡片模式下没搜到：不折腾页码，直接给查词入口
                LookupPanel(query = submitted.trim(), speaker = speaker, hasQuery = true)
            } else {
                // 换章 / 改搜索词都要重建 pager，并直接翻到命中的那一页
                androidx.compose.runtime.key(topicIdx, q) {
                    WordPager(
                        list = list, mode = mode, speaker = speaker, flags = flags,
                        initialPage = if (matchIdx >= 0) matchIdx else 0,
                        onChanged = { version++ }, onWord = { popupWord = it }
                    )
                }
            }
        } else {
            LazyColumn(state = listState, modifier = Modifier.fillMaxSize().padding(top = 6.dp)) {
                if (q.isNotEmpty() && matchIdx < 0) {
                    item {
                        Row(
                            Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFFFFF7E6))
                                .border(1.dp, Color(0xFFF5D9A0), RoundedCornerShape(12.dp))
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                if (topicIdx >= 0) "本章没有「${submitted.trim()}」" else "词库里没有「${submitted.trim()}」",
                                fontSize = 12.sp, color = Color(0xFF9A6B00), modifier = Modifier.weight(1f)
                            )
                            if (topicIdx >= 0) {
                                Text(
                                    "去全部章节找 →", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Accent,
                                    modifier = Modifier.clickable {
                                        topicIdx = -1
                                        flags.edit().putInt("topic", -1).apply()
                                    }.padding(start = 8.dp)
                                )
                            }
                        }
                    }
                    item { LookupPanel(query = submitted.trim(), speaker = speaker, hasQuery = true) }
                }
                itemsIndexed(list) { idx, w ->
                    WordCard(
                        word = w,
                        mode = mode,
                        highlight = q.isNotEmpty() && idx == matchIdx,
                        prefetch = { speaker.prefetch(it) },
                        onWord = { popupWord = it },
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

        popupWord?.let { w ->
            WordPopup(raw = w, speaker = speaker, onClose = { popupWord = null })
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
                Text(
                    "用离线词典再查一次（2.4 万词，含音标和中文释义），查不到再走在线免费词典",
                    fontSize = 11.sp, color = Dim2, textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(10.dp))
                SmallButton("🔍 查这个词") {
                    state = LookState.Loading
                    scope.launch {
                        val r = withContext(Dispatchers.IO) {
                            runCatching {
                                Ecdict.lookup(ctx, query)
                                    ?: LookupCache.get(ctx, query)
                                    ?: OnlineDict.lookup(query)?.also { LookupCache.put(ctx, it) }
                                    ?: throw IllegalStateException("离线词典和在线词典都没查到")
                            }
                        }
                        state = r.fold({ LookState.Ok(it) }, { LookState.Err(it.message ?: "查询失败") })
                    }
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
        if (r.ipa.isNotEmpty()) {
            Text(r.ipa, fontSize = 12.5.sp, color = Accent2, modifier = Modifier.padding(top = 4.dp))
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
        Text("来本机词典", fontSize = 10.5.sp, color = Dim2,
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
    initialPage: Int = 0,
    onChanged: () -> Unit,
    onWord: (String) -> Unit
) {
    val state = rememberPagerState(
        initialPage = initialPage.coerceIn(0, (list.size - 1).coerceAtLeast(0)),
        pageCount = { list.size }
    )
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
            // 滑到哪就把当前 + 下一张的例句音频在后台拉好，点「🔊 例句」不用等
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
                        ExampleText(
                            text = word.ex,
                            accent = Accent,
                            base = Dim,
                            fontSize = 12.5.sp,
                            lineHeight = 19.sp,
                            onWord = onWord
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
    highlight: Boolean = false,
    prefetch: (Int) -> Unit,
    onWord: (String) -> Unit,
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
            .background(if (highlight) AccentSoft else Bg2)
            .border(if (highlight) 1.5.dp else 1.dp, if (highlight) Accent else Line, RoundedCornerShape(14.dp))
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
                    Box(Modifier.padding(start = 8.dp)) {
                        ExampleText(
                            text = word.ex,
                            accent = Accent,
                            base = Dim,
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp,
                            onWord = onWord
                        )
                    }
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

/* ---------- 例句：每个单词都能点，点了悬浮查词 ---------- */

@Composable
private fun ExampleText(
    text: String,
    accent: Color,
    base: Color,
    fontSize: TextUnit,
    lineHeight: TextUnit,
    onWord: (String) -> Unit
) {
    var layout by remember(text) { mutableStateOf<TextLayoutResult?>(null) }
    // 提前算好每个单词在文本里的字符区间，点哪算哪，不依赖链接注解
    val ranges = remember(text) {
        Regex("[A-Za-z][A-Za-z'\u2019-]*").findAll(text)
            .map { it.range.first to it.range.last }
            .toList()
    }
    Text(
        text = text,
        fontSize = fontSize,
        lineHeight = lineHeight,
        color = base,
        modifier = Modifier.fillMaxWidth().pointerInput(text) {
            detectTapGestures { pos ->
                val l = layout ?: return@detectTapGestures
                val off = l.getOffsetForPosition(pos)
                val hit = ranges.firstOrNull { off >= it.first && off <= it.second + 1 }
                    ?: return@detectTapGestures
                onWord(text.substring(hit.first, hit.second + 1))
            }
        },
        onTextLayout = { layout = it }
    )
}

private sealed interface PopState {
    object Loading : PopState
    data class Ok(val r: LookupResult, val from: String) : PopState
    data class Err(val msg: String) : PopState
}

/** 点单词后的悬浮释义卡：先用本地词库，词库没有再用百度翻译（结果存本机） */
@Composable
private fun WordPopup(raw: String, speaker: Speaker, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var state by remember(raw) { mutableStateOf<PopState>(PopState.Loading) }

    val word = remember(raw) {
        raw.trim().trim { c -> !c.isLetter() && c != '\'' && c != '\u2019' && c != '-' }
    }

    LaunchedEffect(raw) {
        state = withContext(Dispatchers.IO) {
            // ① 自带词库
            DataRepository.findWord(ctx, word)?.let { w ->
                val m = if (w.zh.isNotBlank()) listOf(w.pos to w.zh) else emptyList()
                return@withContext PopState.Ok(LookupResult(w.head, ipa = w.ipa, meanings = m), "词库")
            }
            // ② 本机查过的
            LookupCache.get(ctx, word)?.let { return@withContext PopState.Ok(it, "本机缓存") }
            // ③ 离线词典 ECDICT（2.4 万词，含音标和中文释义）
            Ecdict.lookup(ctx, word)?.let { return@withContext PopState.Ok(it, "离线词典") }
            // ④ 在线免费词典（Free Dictionary API，英英释义）
            OnlineDict.lookup(word)?.let {
                LookupCache.put(ctx, it)
                return@withContext PopState.Ok(it, "在线词典")
            }
            PopState.Err("这个词离线词典里没有，网络词典也没查到")
        }
    }

    Box(
        Modifier.fillMaxSize()
            .background(Color(0x40000000))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { onClose() },
        contentAlignment = Alignment.BottomCenter
    ) {
        SelectionContainer {
            Column(
                Modifier.fillMaxWidth()
                    .padding(10.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Bg2)
                    .border(1.dp, Line, RoundedCornerShape(20.dp))
                    // 卡片内部点一下不关闭
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {}
                    .padding(horizontal = 18.dp, vertical = 16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(word, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Ink)
                    Spacer(Modifier.width(10.dp))
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = AccentSoft,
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
                    PopState.Loading -> Text("查询中…", fontSize = 12.5.sp, color = Accent,
                        modifier = Modifier.padding(top = 12.dp))
                    is PopState.Err -> Text(s.msg, fontSize = 12.5.sp, color = Danger, lineHeight = 18.sp,
                        modifier = Modifier.padding(top = 12.dp))
                    is PopState.Ok -> {
                        val r = s.r
                        if (r.ipa.isNotBlank()) {
                            Text(r.ipa, fontSize = 13.sp, color = Accent2, modifier = Modifier.padding(top = 6.dp))
                        }
                        if (r.meanings.isEmpty() && r.translation.isBlank()) {
                            Text("没查到释义", fontSize = 12.5.sp, color = Dim,
                                modifier = Modifier.padding(top = 10.dp))
                        }
                        r.meanings.forEach { (p, m) ->
                            Row(Modifier.padding(top = 8.dp)) {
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
                            modifier = Modifier.padding(top = 10.dp))
                    }
                }
            }
        }
    }
}
