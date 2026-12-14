package com.xunsheng.ce.ui

import android.content.Context
import android.os.Build
import android.speech.tts.TextToSpeech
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xunsheng.ce.data.DataRepository
import com.xunsheng.ce.data.Word
import java.util.Locale

/** 中英互背三档 */
enum class StudyMode(val label: String) {
    BOTH("中英对照"), EN_ONLY("只看英"), ZH_ONLY("只看中")
}

@Composable
fun VocabScreen() {
    val ctx = LocalContext.current
    val vocab = remember { DataRepository.vocab(ctx) }
    val flags = remember { ctx.getSharedPreferences("vocab_flags", Context.MODE_PRIVATE) }
    var query by remember { mutableStateOf("") }
    var topicIdx by remember { mutableIntStateOf(-1) }   // -1 = 全部
    var mode by remember { mutableStateOf(StudyMode.BOTH) }
    var version by remember { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf(false) }

    var tts by remember { mutableStateOf<TextToSpeech?>(null) }
    DisposableEffect(Unit) {
        val engine = TextToSpeech(ctx.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale.UK
            }
        }
        tts = engine
        onDispose { engine.shutdown() }
    }

    fun speak(text: String, rate: Float) {
        val e = tts ?: return
        e.language = Locale.UK
        e.setSpeechRate(rate)
        e.speak(text, TextToSpeech.QUEUE_FLUSH, null, "v")
    }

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
                    onClick = { topicIdx = -1; menu = false }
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
                        onClick = { topicIdx = i; menu = false }
                    )
                }
            }
        }

        /* ---------- 互背三档 ---------- */
        Row(
            Modifier.fillMaxWidth().padding(top = 9.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StudyMode.entries.forEach { m ->
                val on = m == mode
                Surface(
                    shape = RoundedCornerShape(9.dp),
                    color = if (on) AccentSoft else Bg2,
                    modifier = Modifier.border(1.dp, if (on) Accent.copy(alpha = 0.4f) else Line,
                        RoundedCornerShape(9.dp)).clickable { mode = m }
                ) {
                    Text(
                        m.label,
                        fontSize = 11.5.sp,
                        color = if (on) Accent else Dim,
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            Text("共 ${list.size} 词", fontSize = 11.sp, color = Dim2,
                modifier = Modifier.align(Alignment.CenterVertically))
        }

        LazyColumn(Modifier.fillMaxSize().padding(top = 4.dp)) {
            items(list) { w ->
                WordCard(
                    word = w,
                    mode = mode,
                    learned = flags.getBoolean("learned_" + w.head, false),
                    star = flags.getBoolean("star_" + w.head, false),
                    onSpeakWord = { speak(w.head, 0.95f) },
                    onSpeakSentence = { if (w.ex.isNotEmpty()) speak(w.ex, 0.88f) },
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

/** 需要背的那一面盖住，点一下才露出来 */
@Composable
private fun Masked(hidden: Boolean, onReveal: () -> Unit, content: @Composable () -> Unit) {
    if (!hidden) {
        content()
        return
    }
    Box(
        Modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable { onReveal() }
            .then(
                if (Build.VERSION.SDK_INT >= 31) Modifier.blur(6.dp)
                else Modifier.alpha(0.12f)
            )
    ) {
        content()
    }
}

@Composable
private fun WordCard(
    word: Word,
    mode: StudyMode,
    learned: Boolean,
    star: Boolean,
    onSpeakWord: () -> Unit,
    onSpeakSentence: () -> Unit,
    onLearned: () -> Unit,
    onStar: () -> Unit
) {
    var revealEn by remember(word.head, mode) { mutableStateOf(false) }
    var revealZh by remember(word.head, mode) { mutableStateOf(false) }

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
            SmallButton("🔊 单词", false) { onSpeakWord() }
            SmallButton("🔊 例句", false) { onSpeakSentence() }
            SmallButton(if (learned) "✓ 已学过" else "标记已学", learned) { onLearned() }
            Spacer(Modifier.weight(1f))
            if ((mode == StudyMode.ZH_ONLY && !revealEn) || (mode == StudyMode.EN_ONLY && !revealZh)) {
                Text("轻点揭开", fontSize = 10.5.sp, color = Dim2)
            }
        }
    }
}

@Composable
private fun SmallButton(text: String, on: Boolean, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (on) Accent2Soft else Bg3,
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Text(
            text,
            fontSize = 11.5.sp,
            color = if (on) Accent2 else Accent,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        )
    }
}
