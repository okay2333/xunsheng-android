package com.nce.study.ui

import android.content.Context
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nce.study.data.DataRepository
import com.nce.study.data.Word
import android.speech.tts.TextToSpeech
import java.util.Locale

@Composable
fun VocabScreen() {
    val ctx = LocalContext.current
    val vocab = remember { DataRepository.vocab(ctx) }
    val flags = remember { ctx.getSharedPreferences("vocab_flags", Context.MODE_PRIVATE) }
    var query by remember { mutableStateOf("") }
    var topic by remember { mutableStateOf("all") }
    var version by remember { mutableIntStateOf(0) }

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

    fun speak(text: String) {
        val e = tts ?: return
        e.language = Locale.UK
        e.setSpeechRate(0.92f)
        e.speak(text, TextToSpeech.QUEUE_FLUSH, null, "w")
    }

    val list = remember(query, topic, version) {
        val q = query.trim().lowercase()
        vocab.topics.asSequence()
            .filter { topic == "all" || it.name == topic }
            .flatMap { it.words.asSequence() }
            .filter { w ->
                q.isEmpty() || w.w.any { it.lowercase().contains(q) } || w.zh.contains(q)
            }
            .toList()
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("搜索单词或中文释义…", fontSize = 14.sp) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            shape = RoundedCornerShape(12.dp)
        )

        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
            item {
                TopicChip("全部 ${vocab.topics.sumOf { it.words.size }}", topic == "all") { topic = "all" }
            }
            items(vocab.topics) { t ->
                TopicChip(t.label, topic == t.name) { topic = t.name }
            }
        }

        Text("共 ${list.size} 词", fontSize = 11.sp, color = Dim, modifier = Modifier.padding(bottom = 6.dp))

        LazyColumn(Modifier.fillMaxSize()) {
            items(list) { w ->
                WordCard(
                    word = w,
                    learned = flags.getBoolean("learned_" + w.head, false),
                    star = flags.getBoolean("star_" + w.head, false),
                    onSpeak = { speak(w.head) },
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
        }
    }
}

@Composable
private fun TopicChip(text: String, on: Boolean, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (on) Accent.copy(alpha = 0.18f) else Bg2,
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Text(
            text,
            fontSize = 12.sp,
            color = if (on) Color(0xFFCFD9FF) else Dim,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
        )
    }
}

@Composable
private fun WordCard(
    word: Word,
    learned: Boolean,
    star: Boolean,
    onSpeak: () -> Unit,
    onLearned: () -> Unit,
    onStar: () -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 9.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Bg2)
            .padding(13.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                word.display,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color(0xFFE8ECF4),
                modifier = Modifier.clickable(onClick = onSpeak)
            )
            Spacer(Modifier.width(8.dp))
            Text(word.ipa, fontSize = 12.sp, color = Accent2)
            Spacer(Modifier.width(6.dp))
            Text(word.pos, fontSize = 11.sp, color = Warn)
            Spacer(Modifier.weight(1f))
            Text(
                if (star) "★" else "☆",
                fontSize = 16.sp,
                color = if (star) Warn else Color(0xFF5D6675),
                modifier = Modifier.clickable(onClick = onStar)
            )
        }
        Text(word.zh, fontSize = 14.sp, color = Color(0xFFC6CDDB), modifier = Modifier.padding(top = 6.dp))
        if (word.ex.isNotEmpty()) {
            Row(Modifier.padding(top = 6.dp)) {
                Box(Modifier.width(2.dp).height(30.dp).background(Line))
                Text(
                    word.ex,
                    fontSize = 12.5.sp,
                    color = Dim,
                    modifier = Modifier.padding(start = 8.dp)
                )
            }
        }
        Row(Modifier.padding(top = 9.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MiniButton("🔊 朗读", false, onSpeak)
            MiniButton(if (learned) "✓ 已学过" else "标记已学", learned, onLearned)
        }
    }
}

@Composable
private fun MiniButton(text: String, on: Boolean, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (on) Accent2.copy(alpha = 0.16f) else Bg3,
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Text(
            text,
            fontSize = 11.5.sp,
            color = if (on) Accent2 else Dim,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
        )
    }
}